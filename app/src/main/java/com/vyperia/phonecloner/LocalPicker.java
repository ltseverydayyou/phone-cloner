package com.vyperia.phonecloner;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Environment;
import java.io.*;
import java.util.*;

/** A narrow, remote-friendly local picker when Android lacks DocumentsUI.
 *  Deliberately excludes app-private data, Android/data, hidden files and symlinks.
 */
final class LocalPicker {
    interface Selection { void choose(File file, boolean received); }
    private final Activity activity;
    private final boolean folders;
    private final Selection selection;
    private final Runnable access;
    private static final String[] PUBLIC = {"Download","Documents","DCIM","Pictures","Movies","Music","Podcasts","Ringtones","Notifications","Recordings"};
    LocalPicker(Activity activity, boolean folders, Selection selection, Runnable access) {
        this.activity=activity;this.folders=folders;this.selection=selection;this.access=access;
    }
    private String label(int id) {return activity.getString(id);}
    void start() {
        File storage=Environment.getExternalStorageDirectory();
        ArrayList<File> roots=new ArrayList<>();
        ArrayList<String> labels=new ArrayList<>();
        for(String directory:PUBLIC){
            File root=new File(storage,directory);
            if(root.isDirectory()&&root.canRead()){roots.add(root);labels.add(directory);}
        }
        int receivedIndex=labels.size();
        if(!folders)labels.add(label(R.string.local_picker_received));
        labels.add(label(R.string.local_picker_access));
        new AlertDialog.Builder(activity).setTitle(label(R.string.local_picker_title))
            .setItems(labels.toArray(new String[0]),(d,i)->{
                if(i<receivedIndex)browse(roots.get(i),roots.get(i));
                else if(!folders&&i==receivedIndex)received();
                else access.run();
            }).setNegativeButton(label(android.R.string.cancel),null).show();
    }
    static boolean safe(File root,File child) throws IOException {
        String base=root.getCanonicalPath(), original=child.getAbsolutePath(), canonical=child.getCanonicalPath();
        if(!original.equals(canonical)||!(canonical.equals(base)||canonical.startsWith(base+File.separator)))return false;
        for(File next=child;next!=null;next=next.getParentFile()){
            if(java.nio.file.Files.isSymbolicLink(next.toPath())) return false;
            if(next.getAbsolutePath().equals(base))break;
        }
        String relative=canonical.substring(base.length());
        for(String part:relative.split(java.util.regex.Pattern.quote(File.separator)))
            if(part.startsWith(".")||part.equalsIgnoreCase("Android")||(part.equals("Vyperia Phone Cloner")||part.equals("Vyperia Phone Cloner TV")))return false;
        return true;
    }
    static boolean publicSelection(File storage,File candidate)throws IOException {
        File canonical=storage.getCanonicalFile();
        for(String directory:PUBLIC){
            File allowed=new File(canonical,directory);
            if(allowed.getCanonicalFile().equals(allowed)&&safe(allowed,candidate))return true;
        }
        return false;
    }
    private void browse(File root,File dir) {
        // Canonicalize the platform's /sdcard alias, without following child symlinks.
        try {root=root.getCanonicalFile();dir=dir.getCanonicalFile();if(!safe(root,dir))return;}
        catch(IOException e){return;}
        final File base=root, folder=dir;
        new Thread(()->{
            ArrayList<File> rows=new ArrayList<>();
            File[] files=folder.listFiles();
            if(files!=null){
                Arrays.sort(files,Comparator.comparing((File f)->!f.isDirectory()).thenComparing(File::getName,String.CASE_INSENSITIVE_ORDER));
                for(File file:files){
                    try{
                        if(!safe(base,file)||!file.canRead()||(!file.isDirectory()&&(folders||!file.isFile())))continue;
                        rows.add(file);if(rows.size()>=2000)break;
                    }catch(IOException ignored){}
                }
            }
            activity.runOnUiThread(()->{
                if(activity.isFinishing()||activity.isDestroyed())return;
                ArrayList<String> labels=new ArrayList<>();
                boolean parent=!folder.equals(base);
                if(parent)labels.add("..");
                for(File file:rows)labels.add((file.isDirectory()?"▸  ":"    ")+file.getName());
                if(labels.isEmpty()) labels.add(label(R.string.local_picker_empty));
                AlertDialog.Builder dialog=new AlertDialog.Builder(activity).setTitle(folder.getName())
                    .setItems(labels.toArray(new String[0]),(d,i)->{
                        if(parent&&i==0){browse(base,folder.getParentFile());return;}
                        int index=i-(parent?1:0);if(index>=rows.size())return;
                        File picked=rows.get(index);
                        if(picked.isDirectory())browse(base,picked);else selection.choose(picked,false);
                    }).setNegativeButton(label(android.R.string.cancel),null)
                    .setNeutralButton(label(R.string.local_picker_locations),(d,i)->start());
                if(folders) dialog.setPositiveButton(label(R.string.local_picker_add_folder),(d,i)->selection.choose(folder,false));
                dialog.show();
            });
        },"local-picker").start();
    }
    private void received(){
        new Thread(()->{
            ArrayList<File> files=new ArrayList<>();
            try{
                org.json.JSONArray rows=TransferStore.received(activity);
                for(int i=0;i<rows.length();i++){
                    org.json.JSONObject row=rows.getJSONObject(i);
                    if(row.optBoolean("appdata"))continue;
                    files.add(TransferStore.validReceived(activity,row.getString("path")));
                }
            }catch(Exception ignored){}
            activity.runOnUiThread(()->{
                if(activity.isFinishing()||activity.isDestroyed())return;
                String[] labels=new String[Math.max(1,files.size())];
                if(files.isEmpty())labels[0]=label(R.string.local_picker_empty);
                for(int i=0;i<files.size();i++)labels[i]=files.get(i).getName();
                new AlertDialog.Builder(activity).setTitle(label(R.string.local_picker_received)).setItems(labels,(d,i)->{
                    if(i<files.size())selection.choose(files.get(i),true);
                }).setNegativeButton(label(android.R.string.cancel),null).setNeutralButton(label(R.string.local_picker_locations),(d,i)->start()).show();
            });
        },"local-picker-received").start();
    }
}
