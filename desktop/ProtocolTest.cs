using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
namespace Vyperia.PhoneCloner;

// Build-time QA entry point; only explicitly supplied fixture paths are scanned.
// Production executable compiles without this code via a conditional symbol.
internal static class ProtocolTest
{
    internal static int Run(string[] args)
    {
#if QA
        string report=args[^1];
        try {
            if(args[1]=="recv"&&args.Length==6){
                var ip=IPAddress.Parse(args[2]);var destination=args[3];var codefile=args[4];
                var key=RandomNumberGenerator.GetBytes(32);
                var listener=new TcpListener(ip,0);listener.Start();
                try {
                    File.WriteAllText(codefile,Pair.Code(ip,((IPEndPoint)listener.LocalEndpoint).Port,key));
                    using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(3));
                    using var client=listener.AcceptTcpClientAsync(timeout.Token).AsTask().GetAwaiter().GetResult();
                    client.ReceiveTimeout=60000;client.SendTimeout=60000;
                    using var wire=Wire.Connect(client.GetStream(),key,false);
                    var result=Transfer.Receive(wire,destination,(n,f)=>new HashSet<string>{"file","storage"},u=>{},CancellationToken.None);
                    File.WriteAllText(report,$"OK Received {result.Count} into {result.Folder}");
                }finally{listener.Stop();CryptographicOperations.ZeroMemory(key);File.Delete(codefile);}
            }else if(args[1]=="send"&&(args.Length==5||args.Length==6)){
                var p=Pair.Parse(File.ReadAllText(args[2]));
                using var client=new TcpClient(AddressFamily.InterNetwork){ReceiveTimeout=60000,SendTimeout=60000};
                using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(15));
                client.ConnectAsync(p.Host,p.Port,timeout.Token).AsTask().GetAwaiter().GetResult();
                using var wire=Wire.Connect(client.GetStream(),p.Key,true);
                var selected=Transfer.Collect(new[]{args[3]},CancellationToken.None); string? id=null; if(args.Length==6){id=Guid.Parse(args[4]).ToString("D"); selected=selected.Select(f=>new Selected(f.Entry with { path="Files/"+f.Entry.path }, f.Local)).ToList();} int n=Transfer.Send(wire,selected,u=>{},CancellationToken.None,id);
                File.WriteAllText(report,$"OK Sent {n}");
            }else if(args[1]=="qr"&&args.Length==4){using var png=PairQr.Image("vpc1://192.168.123.123:65535/ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopq"); png.Save(args[2],System.Drawing.Imaging.ImageFormat.Png); File.WriteAllText(report,"OK QR encoded");}else if(args[1]=="paths"&&args.Length==3){
                foreach(string p in new[]{"../bad","AUX.txt","a:b","a//b","a/..", "file.","bad\\file",".vpc-x","a/CON","hello "}) {
                    try{SafePath.Clean(p);}catch(IOException){continue;}throw new Exception("Path accepted: "+p);
                }
                try{SafePath.Validate(new[]{new Entry("dir","file",0,0),new Entry("DIR/a","file",0,0)});throw new Exception("Prefix collision accepted");}catch(IOException){}
                try{SafePath.Validate(new[]{new Entry("a","file",0,0),new Entry("A","file",0,0)});throw new Exception("Case collision accepted");}catch(IOException){}
                if(SafePath.Clean("folder/file.txt")!="folder/file.txt")throw new Exception("valid path rejected");
                File.WriteAllText(report,"OK 13 path validation checks");
            }else throw new ArgumentException("Expected QA recv, send or paths.");
            return 0;
        }catch(Exception e){File.WriteAllText(report,e.ToString());return 1;}
#else
        return 2;
#endif
    }
}
