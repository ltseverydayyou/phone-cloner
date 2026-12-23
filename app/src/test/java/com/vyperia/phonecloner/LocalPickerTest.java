package com.vyperia.phonecloner;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class LocalPickerTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void restrictsFallbackToPublicStorage()throws Exception{
        File storage=temp.newFolder("shared").getCanonicalFile();
        File documents=new File(storage,"Documents");
        assertTrue(documents.mkdirs());
        File regular=new File(documents,"notes.txt");assertTrue(regular.createNewFile());
        assertTrue(LocalPicker.publicSelection(storage,regular));
        assertTrue(LocalPicker.publicSelection(storage,documents));
        assertFalse(LocalPicker.publicSelection(storage,storage));
        assertFalse(LocalPicker.publicSelection(storage,new File(storage,"Android/data/private")));
        assertFalse(LocalPicker.publicSelection(storage,new File(documents,".secret")));
        assertFalse(LocalPicker.publicSelection(storage,new File(documents,"../../other")));
        assertFalse(LocalPicker.publicSelection(storage,new File(documents,"Android/data/foo")));
        assertFalse(LocalPicker.publicSelection(storage,new File(storage,"Download/Vyperia Phone Cloner/file")));
        assertFalse(LocalPicker.publicSelection(storage,new File(storage,"Download/Vyperia Phone Cloner TV/file")));
        assertFalse(LocalPicker.publicSelection(storage,new File(storage.getParentFile(),"outside.txt")));
    }
    @Test public void rejectsSymbolicLinkEscapeWhereSupported()throws Exception{
        File base=temp.newFolder("safe").getCanonicalFile(),outside=temp.newFile();
        File child=new File(base,"link");
        try{Files.createSymbolicLink(child.toPath(),outside.toPath());}
        catch(java.io.IOException|UnsupportedOperationException|SecurityException unsupported){return;}
        assertFalse(LocalPicker.safe(base,child));
        assertFalse(LocalPicker.safe(base,new File(base,"../outside")));
    }
}
