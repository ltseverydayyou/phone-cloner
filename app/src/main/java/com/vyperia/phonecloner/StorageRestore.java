package com.vyperia.phonecloner;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.webkit.MimeTypeMap;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Opt-in migration of received shared-storage folders. Never overwrites or removes a file. */
public final class StorageRestore {
    private static final String BATCH = "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}";
    private static final String SHA = "[a-f0-9]{64}";
    private StorageRestore() {}
    static final class Result {
        int copied, present, skipped, failed;
        JSONObject json() throws Exception {return new JSONObject().put("copied",copied).put("present",present).put("skipped",skipped).put("failed",failed);}
    }
    interface MediaIndex {void add(File f);}
    public static JSONObject run(Context ctx) throws Exception {
        File storage=Environment.getExternalStorageDirectory();
        Set<File> roots=new LinkedHashSet<>();
        roots.add(new File(storage,DeviceCompat.publicDownloadPath()).getCanonicalFile());
        File ext=ctx.getExternalFilesDir(null);
        if(ext!=null)roots.add(new File(ext,"Received").getCanonicalFile());
        roots.add(new File(ctx.getFilesDir(),"Received").getCanonicalFile());
        final ArrayList<String> media=new ArrayList<>(64);
        MediaIndex index=f->{
            String name=f.getName();int dot=name.lastIndexOf('.');
            if(dot<0)return;
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));
            if(mime!=null&&(mime.startsWith("image/")||mime.startsWith("video/")||mime.startsWith("audio/"))){
                media.add(f.getAbsolutePath());if(media.size()>=64){MediaScannerConnection.scanFile(ctx,media.toArray(new String[0]),null,null);media.clear();}
            }
        };
        Result result=restore(roots,new File(ctx.getFilesDir(),"receipts"),storage,index);
        if(!media.isEmpty())MediaScannerConnection.scanFile(ctx,media.toArray(new String[0]),null,null);
        return result.json();
    }
    static Result restore(Collection<File> roots,File receipts,File storage,MediaIndex index) throws Exception {
        Result result=new Result();
        for(File root:roots){
            File[] batches=root.listFiles();if(batches==null)continue;
            Arrays.sort(batches,Comparator.comparingLong(File::lastModified).reversed());
            for(File batch:batches){
                checkCancelled();
                if(!batch.getName().matches(BATCH)||!batch.isDirectory()||Files.isSymbolicLink(batch.toPath()))continue;
                File folder=Paths.inside(root,batch.getName()+"/Storage");
                if(!folder.isDirectory()||Files.isSymbolicLink(folder.toPath()))continue;
                File receipt=Paths.inside(receipts,batch.getName()+".json");
                if(!receipt.isFile()||Files.isSymbolicLink(receipt.toPath())){result.skipped++;continue;}
                Set<String> approved=receiptHashes(receipt);
                if(approved.isEmpty()){result.skipped++;continue;}
                walk(folder,folder,storage,approved,index,result,0);
            }
        }
        return result;
    }
    private static Set<String> receiptHashes(File receipt) throws IOException {
        Set<String> result=new HashSet<>();
        // 50,000 entries at roughly 80 bytes each, with room for receipt metadata.
        if(receipt.length()>8_000_000L)return result;
        try{
            JSONObject saved=new JSONObject(new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.UTF_8));
            if(!saved.optString("manifest").matches(SHA))return result;
            Iterator<String> keys=saved.keys();
            while(keys.hasNext()){
                String key=keys.next(),value=saved.optString(key);
                if(key.matches("[0-9]{1,5}")&&value.matches(SHA))result.add(value);
            }
        }catch(Exception invalid){return Collections.emptySet();}
        return result;
    }
    private static void walk(File base,File directory,File storage,Set<String> approved,MediaIndex index,Result out,int depth) throws Exception{
        if(depth>45){out.skipped++;return;}
        File[] children=directory.listFiles();if(children==null){out.failed++;return;}
        for(File file:children){
            checkCancelled();
            try{
                if(Files.isSymbolicLink(file.toPath())){out.skipped++;continue;}
                String relative=base.toPath().relativize(file.toPath()).toString().replace(File.separatorChar,'/');
                if(!eligible(relative)){out.skipped++;continue;}
                if(file.isDirectory()){walk(base,file,storage,approved,index,out,depth+1);continue;}
                if(!file.isFile())continue;
                restoreOne(file,storage,relative,approved,index,out);
            }catch(InterruptedIOException interrupted){throw interrupted;}
            catch(Exception inaccessible){out.failed++;}
        }
    }
    static boolean eligible(String relative){
        try{Paths.clean(relative);}catch(IOException invalid){return false;}
        String lower=relative.toLowerCase(Locale.ROOT);
        if(lower.equals("android"))return true; // allow descending into Android/media only
        if(lower.startsWith("android/")&&!lower.equals("android/media")&&!lower.startsWith("android/media/"))return false;
        if(lower.equals("download/vyperia phone cloner")||lower.startsWith("download/vyperia phone cloner/"))return false;
        for(String part:lower.split("/"))if(part.startsWith(".vpc-")||part.matches(".*\\.previous-[0-9a-f]{8}"))return false;
        return true;
    }
    static void restoreOne(File source,File storage,String relative,Set<String> approved,MediaIndex index,Result out) throws Exception {
        if(!eligible(relative)||relative.equalsIgnoreCase("android")||relative.equalsIgnoreCase("android/media")){out.skipped++;return;}
        File target=Paths.inside(storage,relative);
        if(hasSymlink(storage,target)){out.skipped++;return;}
        if(target.exists()){
            if(!target.isFile()||target.length()!=source.length()){out.skipped++;return;}
            String sourceHash=TransferStore.digest(source);
            if(approved.contains(sourceHash)&&sourceHash.equals(TransferStore.digest(target)))out.present++;
            else out.skipped++;
            return;
        }
        File parent=target.getParentFile();
        if(parent==null||(!parent.isDirectory()&&!parent.mkdirs()))throw new IOException("Unable to create destination folder");
        if(hasSymlink(storage,target)||target.exists()){out.skipped++;return;}
        if(source.length()>storage.getUsableSpace()-16*1024*1024){out.failed++;return;}
        File temp=File.createTempFile(".vpc-restore-",".tmp",parent);
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(InputStream in=new BufferedInputStream(new FileInputStream(source),262144);FileOutputStream stream=new FileOutputStream(temp);BufferedOutputStream outStream=new BufferedOutputStream(stream,262144)){
                byte[] buffer=new byte[262144];int n;long size=0;
                while((n=in.read(buffer))!=-1){checkCancelled();if(n==0)continue;outStream.write(buffer,0,n);hash.update(buffer,0,n);size+=n;}
                if(size!=source.length())throw new IOException("Source changed during restore");
                outStream.flush();stream.getFD().sync();
            }
            if(!approved.contains(Paths.hex(hash.digest()))){out.skipped++;return;}
            if(hasSymlink(storage,target)||target.exists()){out.skipped++;return;}
            // No REPLACE_EXISTING: a file created concurrently must be preserved.
            try{Files.move(temp.toPath(),target.toPath());}catch(FileAlreadyExistsException collision){out.skipped++;return;}
            if(source.lastModified()>0)target.setLastModified(source.lastModified());
            out.copied++;
            index.add(target);
        }finally{if(temp.exists())temp.delete();}
    }
    private static boolean hasSymlink(File storage,File target) throws IOException {
        File current=target;
        while(current!=null&&!current.equals(storage)){
            if(Files.isSymbolicLink(current.toPath()))return true;
            current=current.getParentFile();
        }
        return current==null;
    }
    private static void checkCancelled() throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Restore cancelled");
    }
}
