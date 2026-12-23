package com.vyperia.phonecloner;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

public class StorageRestoreTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    static final String BATCH="c0e1da00-1234-4321-8000-0123456789ab";
    File write(File root,String name,String value)throws Exception{
        File f=new File(root,name);f.getParentFile().mkdirs();
        Files.write(f.toPath(),value.getBytes(StandardCharsets.UTF_8));return f;
    }
    void receipt(File receipts,String... hashes)throws Exception{
        JSONObject r=new JSONObject().put("manifest",String.join("",Collections.nCopies(64,"a")));
        for(int i=0;i<hashes.length;i++)r.put(String.valueOf(i),hashes[i]);
        write(receipts,BATCH+".json",r.toString());
    }
    @Test public void restoresOnlyVerifiedFilesIntoOriginalSharedFolders()throws Exception{
        File received=temp.newFolder(),receipts=temp.newFolder(),storage=temp.newFolder();
        File ok=write(received,BATCH+"/Storage/DCIM/Camera/photo.jpg","photo");
        File nested=write(received,BATCH+"/Storage/Music/song.mp3","audio");
        write(received,BATCH+"/Storage/Pictures/unverified.png","unverified");
        write(received,BATCH+"/Storage/Android/data/secret.txt","photo");
        write(received,BATCH+"/Storage/Download/Vyperia Phone Cloner/unsafe.jpg","photo");
        receipt(receipts,TransferStore.digest(ok),TransferStore.digest(nested));
        List<File> scanned=new ArrayList<>();
        StorageRestore.Result r=StorageRestore.restore(Collections.singleton(received),receipts,storage,scanned::add);
        assertEquals(2,r.copied); assertTrue(r.skipped>=3);
        assertEquals("photo",new String(Files.readAllBytes(new File(storage,"DCIM/Camera/photo.jpg").toPath()),StandardCharsets.UTF_8));
        assertEquals(2,scanned.size());assertTrue(ok.exists());assertTrue(nested.exists());
        assertFalse(new File(storage,"Pictures/unverified.png").exists());
    }
    @Test public void willNotOverwriteConflictsAndRepeatsSkipIdentical()throws Exception{
        File received=temp.newFolder(),receipts=temp.newFolder(),storage=temp.newFolder();
        File ok=write(received,BATCH+"/Storage/Download/current.txt","incoming");
        File conflict=write(storage,"Download/current.txt","my original");
        File same=write(received,BATCH+"/Storage/Download/same.txt","same");write(storage,"Download/same.txt","same");
        receipt(receipts,TransferStore.digest(ok),TransferStore.digest(same));
        StorageRestore.Result r=StorageRestore.restore(Collections.singleton(received),receipts,storage,f->{});
        assertEquals(1,r.present);assertEquals(1,r.skipped);assertEquals(0,r.copied);
        assertEquals("my original",new String(Files.readAllBytes(conflict.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void rejectsProtectedAndTraversalPaths(){
        assertFalse(StorageRestore.eligible("Android/data/com.example/file"));
        assertFalse(StorageRestore.eligible("Android/obb/file"));
        assertFalse(StorageRestore.eligible("Download/Vyperia Phone Cloner/batch/file"));
        assertFalse(StorageRestore.eligible("../file"));
        assertTrue(StorageRestore.eligible("Android/media/com.example/Photos/file"));
        assertTrue(StorageRestore.eligible("DCIM/Camera/file"));
    }
}
