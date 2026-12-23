using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
namespace Vyperia.PhoneCloner;

internal record Entry(string path, string kind, long size, long modified);
internal record Selected(Entry Entry, string Local);
internal record Update(string Status,long Bytes,long Total,int Count,int Files);
internal record Pair(IPAddress Host,int Port,byte[] Key,string Wifi,string Password)
{
    internal static Pair Parse(string raw)
    {
        if(!Uri.TryCreate(raw.Trim(),UriKind.Absolute,out var uri) || uri.Scheme!="vpc1" || !IPAddress.TryParse(uri.Host,out var ip) || ip.AddressFamily!=AddressFamily.InterNetwork || uri.Port<1 || uri.Port>65535 || uri.UserInfo.Length!=0 || uri.Fragment.Length!=0)
            throw new IOException("Paste a valid Wi-Fi pairing code from the receiver.");
        byte[] key;
        try { var token=uri.AbsolutePath.TrimStart('/'); if(token.Length!=43) throw new FormatException(); key=Convert.FromBase64String(token.Replace('-','+').Replace('_','/')+"="); }
        catch(FormatException){ throw new IOException("Pairing key is incomplete."); }
        if(key.Length!=32) throw new IOException("Pairing key is incomplete.");
        var query=uri.Query.TrimStart('?').Split('&',StringSplitOptions.RemoveEmptyEntries).Select(x=>x.Split('=',2)).Where(x=>x.Length==2).GroupBy(x=>x[0]).ToDictionary(x=>x.Key,x=>Uri.UnescapeDataString(x.First()[1]));
        return new(ip,uri.Port,key,query.GetValueOrDefault("wifi",""),query.GetValueOrDefault("pass",""));
    }
    internal static string Code(IPAddress ip,int port,byte[] key) => $"vpc1://{ip}:{port}/{Convert.ToBase64String(key).TrimEnd('=').Replace('+','-').Replace('/','_')}";
}
internal static class SafePath
{
    static readonly Regex Device = new(@"^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]|CONIN\$|CONOUT\$)(\.|$)",RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);
    internal static string Clean(string path)
    {
        if(string.IsNullOrEmpty(path)||path.Length>1024||path.StartsWith('/')||path.Contains('\\')||path.Contains(':')) throw new IOException("Invalid destination path.");
        foreach(var part in path.Split('/')) {
            if(part.Length==0||part.Length>240||part=="."||part==".."||part.EndsWith(' ')||part.EndsWith('.')||part.IndexOfAny(Path.GetInvalidFileNameChars())>=0||part.Any(x=>x<32||x==127)||Device.IsMatch(part)||part.StartsWith(".vpc-",StringComparison.OrdinalIgnoreCase))
                throw new IOException("Unsupported Windows file name: "+part);
        }
        return path;
    }
    internal static string Inside(string root,string relative)
    {
        var path=Path.GetFullPath(Path.Combine(root,Clean(relative).Replace('/',Path.DirectorySeparatorChar)));
        if(!path.StartsWith(Path.TrimEndingDirectorySeparator(Path.GetFullPath(root))+Path.DirectorySeparatorChar,StringComparison.OrdinalIgnoreCase))
            throw new IOException("File leaves destination folder.");
        return path;
    }
    internal static void NoLinks(string path)
    {
        string? at=Path.GetFullPath(path);
        while(at!=null) {
            if((File.Exists(at)||Directory.Exists(at))&&(File.GetAttributes(at)&FileAttributes.ReparsePoint)!=0) throw new IOException("Symbolic links and junctions are not transferred.");
            at=Path.GetDirectoryName(at);
        }
    }
    internal static void Validate(IEnumerable<Entry> items)
    {
        var paths=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach(var e in items) {
            Clean(e.path);
            if(!paths.Add(e.path)) throw new IOException("Duplicate destination: "+e.path);
        }
        foreach(string p in paths) {
            int slash=p.LastIndexOf('/');
            while(slash>=0) {
                if(paths.Contains(p[..slash])) throw new IOException("A file conflicts with a folder in the transfer.");
                slash=p.LastIndexOf('/',slash-1<0?0:slash-1);
                if(slash==0) break;
            }
        }
    }
}
internal static class Transfer
{
    internal static readonly string[] Kinds=["file","storage","app","appdata","contacts"];
    const int MaxFiles=50000;
    const long MaxBytes=8L*1024*1024*1024*1024;
    internal static List<Selected> Collect(IEnumerable<string> paths,CancellationToken cancel)
    {
        var list=new List<Selected>();
        foreach(string item in paths) {
            cancel.ThrowIfCancellationRequested();
            string full=Path.GetFullPath(item);
            SafePath.NoLinks(full);
            if(File.Exists(full)) Add(full,Path.GetFileName(full));
            else if(Directory.Exists(full)) {
                string folder=Path.GetFileName(Path.TrimEndingDirectorySeparator(full));
                if(folder=="") throw new IOException("Select a folder, not a whole drive.");
                foreach(var f in Directory.EnumerateFiles(full,"*",new EnumerationOptions{RecurseSubdirectories=true,AttributesToSkip=FileAttributes.ReparsePoint,IgnoreInaccessible=false})) {
                    cancel.ThrowIfCancellationRequested();
                    Add(f,folder+"/"+Path.GetRelativePath(full,f).Replace('\\','/'));
                }
            } else throw new IOException("File or folder no longer exists.");
        }
        if(list.Count==0) throw new IOException("No files selected.");
        SafePath.Validate(list.Select(x=>x.Entry));
        return list;
        void Add(string f,string relative) {
            if(list.Count>=MaxFiles) throw new IOException("Choose at most 50,000 files.");
            SafePath.NoLinks(f);
            var info=new FileInfo(f);
            if(info.Length>MaxBytes) throw new IOException("File exceeds size limit.");
            list.Add(new(new(SafePath.Clean(relative),"file",info.Length,new DateTimeOffset(info.LastWriteTimeUtc).ToUnixTimeMilliseconds()),f));
        }
    }
    static JsonElement Read(Wire wire,string type)
    {
        using var d=JsonDocument.Parse(wire.Text());
        var root=d.RootElement;
        if(root.TryGetProperty("error",out var error)) throw new IOException(error.GetString()??"Peer reported an error.");
        if(root.GetProperty("type").GetString()!=type) throw new IOException("Unexpected transfer response.");
        return root.Clone();
    }
    static void Write(Wire wire,object value)=>wire.Text(JsonSerializer.Serialize(value));
    static bool Bool(JsonElement e,string p)=>e.TryGetProperty(p,out var v)&&v.ValueKind==JsonValueKind.True;
    static int Int(JsonElement e,string p)=>e.TryGetProperty(p,out var v)&&v.TryGetInt32(out int n)?n:0;
    internal static int Send(Wire wire,IReadOnlyList<Selected> files,Action<Update> progress,CancellationToken token,string? transferId=null)
    {
        if(files.Count<1||files.Count>MaxFiles) throw new IOException("Choose between 1 and 50,000 files.");
        SafePath.Validate(files.Select(f=>f.Entry));
        Write(wire,new {type="manifest",id=transferId??Guid.NewGuid().ToString("D"),count=files.Count,name=Environment.MachineName,resume=0});
        // Unicode can enlarge JSON considerably. Bound each page by bytes as well as row count.
        var page=new List<Entry>();
        foreach(var f in files) {
            token.ThrowIfCancellationRequested();
            page.Add(f.Entry);
            if(page.Count==40){ Write(wire,new {type="entries",files=page}); page.Clear(); }
        }
        if(page.Count>0) Write(wire,new {type="entries",files=page});
        progress(new("Waiting for receiver approval",0,0,0,0));
        var accepted=Read(wire,"accept").GetProperty("kinds").EnumerateArray().Select(v=>v.GetString()).ToHashSet();
        long total=files.Where(f=>accepted.Contains(f.Entry.kind)).Sum(x=>x.Entry.size), done=0;
        int count=files.Count(f=>accepted.Contains(f.Entry.kind)),finished=0;
        byte[] b=new byte[Wire.Max];
        for(int i=0;i<files.Count;i++) {
            var f=files[i]; if(!accepted.Contains(f.Entry.kind)) continue;
            token.ThrowIfCancellationRequested();
            Write(wire,new{type="file",index=i}); var ready=Read(wire,"ready");
            if(Bool(ready,"skip")) {done+=f.Entry.size;progress(new(f.Entry.path,done,total,++finished,count));continue;}
            if(Int(ready,"resume")==1) throw new IOException("Receiver requested unsupported resume.");
            SafePath.NoLinks(f.Local);
            using var input=new FileStream(f.Local,FileMode.Open,FileAccess.Read,FileShare.Read,Wire.Max,FileOptions.SequentialScan);
            if(input.Length!=f.Entry.size||new DateTimeOffset(File.GetLastWriteTimeUtc(f.Local)).ToUnixTimeMilliseconds()!=f.Entry.modified) throw new IOException("File changed; add again: "+f.Entry.path);
            using var hash=IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
            long remaining=f.Entry.size;
            progress(new(f.Entry.path,done,total,finished,count));
            while(remaining>0){
                token.ThrowIfCancellationRequested();
                int n=input.Read(b,0,(int)Math.Min(b.Length,remaining));
                if(n==0) throw new IOException("File ended early.");
                hash.AppendData(b,0,n);wire.Write(b.AsSpan(0,n));remaining-=n;done+=n;
                progress(new(f.Entry.path,done,total,finished,count));
            }
            if(input.ReadByte()!=-1) throw new IOException("File grew during transfer.");
            Write(wire,new{type="checksum",sha256=Convert.ToHexStringLower(hash.GetHashAndReset())});
            Read(wire,"verified");
            progress(new(f.Entry.path,done,total,++finished,count));
        }
        Write(wire,new{type="done"});Read(wire,"done"); return finished;
    }
    internal static (int Count,string Folder) Receive(Wire wire,string destination,Func<string,List<Entry>,HashSet<string>> consent,Action<Update> progress,CancellationToken token)
    {
        var hello=Read(wire,"manifest");
        int count=hello.GetProperty("count").GetInt32();
        if(count<1||count>MaxFiles) throw new IOException("Invalid file count.");
        var files=new List<Entry>(count);
        while(files.Count<count) {
            token.ThrowIfCancellationRequested();
            var page=Read(wire,"entries").GetProperty("files");
            if(page.GetArrayLength()<1||page.GetArrayLength()>100||files.Count+page.GetArrayLength()>count) throw new IOException("Invalid manifest page.");
            foreach(var row in page.EnumerateArray()){
                var path=SafePath.Clean(row.GetProperty("path").GetString()??"");
                var kind=row.GetProperty("kind").GetString()??"";
                long size=row.GetProperty("size").GetInt64(),modified=row.TryGetProperty("modified",out var m)?m.GetInt64():0;
                if(size<0||size>MaxBytes||!Kinds.Contains(kind)) throw new IOException("Unsupported file entry.");
                files.Add(new(path,kind,size,modified));
            }
        }
        SafePath.Validate(files);
        string name=hello.TryGetProperty("name",out var n)?n.GetString()??"Other device":"Other device";
        name=new string(name.Take(120).Where(c=>!char.IsControl(c)).ToArray());
        var accepted=consent(name,files);
        accepted.IntersectWith(Kinds);
        token.ThrowIfCancellationRequested();
        if(accepted.Count==0){Write(wire,new{error="Transfer declined by receiver"});throw new IOException("Transfer declined.");}
        long total=files.Where(f=>accepted.Contains(f.kind)).Sum(f=>f.size);
        int wanted=files.Count(f=>accepted.Contains(f.kind));
        if(wanted==0) throw new IOException("No file types selected.");
        destination=Path.GetFullPath(destination); SafePath.NoLinks(destination);
        if(new DriveInfo(Path.GetPathRoot(destination)!).AvailableFreeSpace<total+16*1024*1024) throw new IOException("Not enough available storage.");
        string folder=Path.Combine(destination,"Received-"+DateTime.Now.ToString("yyyyMMdd-HHmmss")+"-"+Guid.NewGuid().ToString("N")[..8]);
        Directory.CreateDirectory(folder);
        Write(wire,new{type="accept",kinds=accepted});
        byte[] buffer=new byte[Wire.Max];long done=0;int finished=0;
        for(int i=0;i<files.Count;i++){
            token.ThrowIfCancellationRequested();
            var f=files[i];if(!accepted.Contains(f.kind)) continue;
            if(Read(wire,"file").GetProperty("index").GetInt32()!=i) throw new IOException("File order mismatch.");
            string target=SafePath.Inside(folder,f.path);var parent=Path.GetDirectoryName(target)!;
            SafePath.NoLinks(parent);Directory.CreateDirectory(parent);SafePath.NoLinks(parent);
            string part=Path.Combine(folder,".vpc-"+Guid.NewGuid().ToString("N")+".part");
            try {
                using var hash=IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
                // No resume negotiation yet; sender uses the documented legacy ready response.
                Write(wire,new{type="ready",skip=false});
                progress(new(f.path,done,total,finished,wanted));
                using(var output=new FileStream(part,FileMode.CreateNew,FileAccess.Write,FileShare.None,Wire.Max,FileOptions.SequentialScan)){
                    long remaining=f.size;
                    while(remaining>0){
                        token.ThrowIfCancellationRequested();
                        int len=wire.ReadInto(buffer);
                        if(len>remaining)throw new IOException("File size mismatch.");
                        output.Write(buffer,0,len);hash.AppendData(buffer,0,len);remaining-=len;done+=len;
                        progress(new(f.path,done,total,finished,wanted));
                    }
                    output.Flush(true);
                }
                string check=Read(wire,"checksum").GetProperty("sha256").GetString()??"";
                if(check!=Convert.ToHexStringLower(hash.GetHashAndReset())) throw new IOException("Checksum failed: "+f.path);
                SafePath.NoLinks(parent);File.Move(part,target,false);
                if(f.modified>0)try{File.SetLastWriteTimeUtc(target,DateTimeOffset.FromUnixTimeMilliseconds(f.modified).UtcDateTime);}catch(ArgumentOutOfRangeException){}catch(IOException){}
                Write(wire,new{type="verified"});
                progress(new(f.path,done,total,++finished,wanted));
            } finally {if(File.Exists(part))File.Delete(part);}
        }
        Read(wire,"done");Write(wire,new{type="done"});return(finished,folder);
    }
}
