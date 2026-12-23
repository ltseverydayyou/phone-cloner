package com.vyperia.phonecloner;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.annotation.TargetApi;
import java.io.*;

/** Save an additional public Download using the system MediaStore without broad file access. */
final class LocalExport {
    private LocalExport() {}
    @TargetApi(29) static void save(Context context,File source,String mime)throws IOException{
        if(Build.VERSION.SDK_INT<29)throw new IOException("Save dialog unavailable");
        android.content.ContentResolver resolver=context.getContentResolver();
        ContentValues metadata=new ContentValues();
        metadata.put(MediaStore.Downloads.DISPLAY_NAME,source.getName());
        metadata.put(MediaStore.Downloads.MIME_TYPE,mime==null?"application/octet-stream":mime);
        metadata.put(MediaStore.Downloads.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS+"/");
        metadata.put(MediaStore.Downloads.IS_PENDING,1);
        // Insert requests a separate file; no preexisting URI is ever opened or modified.
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,metadata);
        if(uri==null)throw new IOException("Could not save this file");
        boolean committed=false;
        try{
            try(InputStream in=new FileInputStream(source);OutputStream out=resolver.openOutputStream(uri,"w")){
                if(out==null)throw new IOException("Could not save this file");
                byte[] buffer=new byte[131072];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }
            ContentValues finished=new ContentValues();finished.put(MediaStore.Downloads.IS_PENDING,0);
            committed=resolver.update(uri,finished,null,null)==1;
            if(!committed)throw new IOException("Could not save this file");
        }finally{
            if(!committed)try{resolver.delete(uri,null,null);}catch(Exception ignored){}
        }
    }
}
