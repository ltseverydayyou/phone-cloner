package com.vyperia.phonecloner;

import android.Manifest;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

public final class Content {
    private final Context ctx;
    private final AppState state;
    private final ArrayList<Source> rows = new ArrayList<>();
    private final HashSet<String> seen = new HashSet<>();
    private int skipped;
    public Content(Context ctx) { this.ctx = ctx; state = AppState.get(ctx); }
    private void add(Source row) throws Exception {
        if (rows.size() >= 50000) throw new IOException("Choose fewer than 50,000 files at a time");
        if (seen.add(row.mode + ":" + row.from)) rows.add(row);
        if (rows.size() % 100 == 0) state.detail = "Found " + rows.size() + " files";
    }
    public void finish() throws Exception { state.add(rows, skipped); }

    public void uri(Uri uri, String prefix) throws Exception {
        uri(uri, prefix, false);
    }
    public void shared(Uri uri) throws Exception { uri(uri, "Files/", true); }
    private void uri(Uri uri, String prefix, boolean keepCopy) throws Exception {
        String name = "file";
        long size = -1, modified = 0;
        try (Cursor cur = ctx.getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int n = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME), s = cur.getColumnIndex(OpenableColumns.SIZE);
                int m = cur.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (n >= 0) name = cur.getString(n);
                if (s >= 0 && !cur.isNull(s)) size = cur.getLong(s);
                if (m >= 0) modified = cur.getLong(m);
            }
        }
        String path = prefix + Paths.name(name);
        if (size < 0 || keepCopy) {
            File stage;
            if (keepCopy) {
                File dir = new File(ctx.getFilesDir(), "shared");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not prepare shared files");
                if (dir.getUsableSpace() < Math.max(0, size) + 10485760) throw new IOException("Storage is full");
                stage = File.createTempFile("shared-", "-" + Paths.name(name), dir);
            } else stage = exportFile("picked-", "-" + Paths.name(name));
            try (InputStream in = ctx.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(stage)) {
                if (in == null) throw new IOException("Cannot open " + name);
                copy(in, out);
            } catch (Exception e) { stage.delete(); throw e; }
            add(fileSource(stage, path, "file"));
        } else add(new Source(uri.toString(), path, "file", "uri", size, modified));
    }

    public void tree(Uri tree) throws Exception {
        String id = DocumentsContract.getTreeDocumentId(tree);
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, id);
        String name = "Folder";
        try (Cursor cur = ctx.getContentResolver().query(root, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        }
        treeWalk(tree, id, "Folders/" + Paths.name(name) + "/", 0);
    }
    private void treeWalk(Uri tree, String id, String prefix, int depth) throws Exception {
        if (depth > 40) { skipped++; return; }
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try (Cursor cur = ctx.getContentResolver().query(children, cols, null, null, null)) {
            if (cur == null) { skipped++; return; }
            while (cur.moveToNext()) {
                String child = cur.getString(0), name = Paths.name(cur.getString(1)), type = cur.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(type)) treeWalk(tree, child, prefix + name + "/", depth + 1);
                else uri(DocumentsContract.buildDocumentUriUsingTree(tree, child), prefix);
            }
        } catch (SecurityException e) { skipped++; }
    }

    public void folder(File dir, String prefix, String kind) throws Exception {
        diskWalk(dir, dir.getCanonicalPath(), prefix, kind, 0);
    }
    private void diskWalk(File dir, String base, String prefix, String kind, int depth) throws Exception {
        if (depth > 40) { skipped++; return; }
        File[] files = dir.listFiles();
        if (files == null) { skipped++; return; }
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File file : files) {
            String canonical = file.getCanonicalPath();
            if (!canonical.startsWith(base + "/")) { skipped++; continue; }
            String relative = canonical.substring(base.length() + 1);
            if (relative.equals("Android/data") || relative.equals("Android/obb") || relative.startsWith("Download/Vyperia Phone Cloner")) continue;
            if (file.isDirectory()) diskWalk(file, base, prefix, kind, depth + 1);
            else if (file.isFile() && file.canRead()) {
                StringBuilder safe = new StringBuilder(prefix);
                for (String part : relative.split("/")) safe.append(Paths.name(part)).append('/');
                safe.setLength(safe.length() - 1);
                add(fileSource(file, safe.toString(), kind));
            } else skipped++;
        }
    }
    /** Explicit selection from our local-picker fallback, never from an arbitrary path passed to JS. */
    void local(File selected, boolean folder, boolean received) throws Exception {
        File root=selected.getCanonicalFile();
        if(received){
            File verified=TransferStore.validReceived(ctx,root.getPath());
            if(!verified.canRead())throw new IOException("File unavailable");
            add(fileSource(verified,"Files/"+Paths.name(verified.getName()),"file"));return;
        }
        File storage=Environment.getExternalStorageDirectory().getCanonicalFile();
        if(!LocalPicker.publicSelection(storage,root))throw new IOException("Choose a shared file");
        if(folder&&root.isDirectory())localWalk(root,root,"Folders/"+Paths.name(root.getName())+"/",0);
        else if(root.isFile()&&root.canRead())add(fileSource(root,"Files/"+Paths.name(root.getName()),"file"));
        else throw new IOException("File unavailable");
    }
    private void localWalk(File root,File dir,String prefix,int depth)throws Exception{
        if(depth>40){skipped++;return;}
        File[] files=dir.listFiles();if(files==null){skipped++;return;}
        Arrays.sort(files,Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));
        for(File file:files){
            if(!LocalPicker.safe(root,file)||!file.canRead()){skipped++;continue;}
            if(file.isDirectory())localWalk(root,file,prefix+Paths.name(file.getName())+"/",depth+1);
            else if(file.isFile())add(fileSource(file,prefix+Paths.name(file.getName()),"file"));
        }
    }
    public void allStorage(boolean remote) throws Exception {
        File root = Environment.getExternalStorageDirectory();
        folder(root, "Storage/", "storage");
        if (remote) {
            remote(new File(root, "Android/data").getPath(), "App data/Android/data/", 0);
            remote(new File(root, "Android/obb").getPath(), "App data/Android/obb/", 0);
        }
    }
    public void remote(String path, String prefix, int depth) throws Exception {
        if (depth > 40) { skipped++; return; }
        IFileAccess service = Privilege.get();
        if (service == null) throw new IOException("Connect Shizuku in Settings first");
        for (int offset = 0;;) {
            JSONObject result = new JSONObject(service.list(path, offset));
            if (result.has("error")) { skipped++; state.note(path + ": " + result.getString("error")); return; }
            JSONArray children = result.getJSONArray("files");
            for (int i = 0; i < children.length(); i++) {
                JSONObject row = children.getJSONObject(i);
                String child = row.getString("path"), name = Paths.name(row.getString("name"));
                if (child.contains("/com.vyperia.phonecloner")) continue;
                if (row.getBoolean("dir")) remote(child, prefix + name + "/", depth + 1);
                else add(new Source(child, prefix + name, "appdata", "remote", row.getLong("size"), row.optLong("modified")));
            }
            offset += children.length();
            if (children.length() == 0 || offset >= result.getInt("total")) break;
        }
    }

    public static Source fileSource(File file, String path, String kind) throws Exception {
        return new Source(file.getPath(), path, kind, "file", file.length(), file.lastModified());
    }
    public static JSONArray apps(Context ctx) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        List<PackageInfo> apps = pm.getInstalledPackages(0);
        apps.sort(Comparator.comparing(p -> p.applicationInfo.loadLabel(pm).toString(), String.CASE_INSENSITIVE_ORDER));
        JSONArray out = new JSONArray();
        for (PackageInfo pkg : apps) {
            ApplicationInfo info = pkg.applicationInfo;
            if (info == null || info.sourceDir == null) continue;
            long size = new File(info.sourceDir).length();
            if (info.splitSourceDirs != null) for (String split : info.splitSourceDirs) size += new File(split).length();
            out.put(new JSONObject().put("id", pkg.packageName).put("name", info.loadLabel(pm)).put("version", pkg.versionName)
                .put("system", (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0).put("size", size)
                .put("splits", info.splitSourceDirs == null ? 0 : info.splitSourceDirs.length));
        }
        return out;
    }
    public void app(String id, boolean data) throws Exception {
        PackageInfo pkg = ctx.getPackageManager().getPackageInfo(id, 0);
        ApplicationInfo info = pkg.applicationInfo;
        if (info == null || info.sourceDir == null) throw new IOException("App is unavailable");
        File zip = exportFile(id + "-", ".apks");
        state.detail = "Preparing " + info.loadLabel(ctx.getPackageManager());
        try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zip)))) {
            out.setLevel(0);
            JSONObject manifest = new JSONObject().put("package", id).put("label", info.loadLabel(ctx.getPackageManager()))
                .put("version", pkg.versionName).put("minSdk", info.minSdkVersion).put("format", "Vyperia Phone Cloner 1");
            out.putNextEntry(new ZipEntry("manifest.json"));
            out.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            zipFile(out, new File(info.sourceDir), "base.apk");
            if (info.splitSourceDirs != null) {
                int i = 0;
                for (String path : info.splitSourceDirs) zipFile(out, new File(path), "split_" + i++ + ".apk");
            }
        } catch (Exception e) { zip.delete(); throw e; }
        add(fileSource(zip, "Apps/" + Paths.name(info.loadLabel(ctx.getPackageManager()).toString()) + "-" + Paths.name(id) + ".apks", "app"));
        if (data) {
            File root = Environment.getExternalStorageDirectory();
            remote(new File(root, "Android/data/" + id).getPath(), "App data/Android/data/" + id + "/", 0);
            remote(new File(root, "Android/obb/" + id).getPath(), "App data/Android/obb/" + id + "/", 0);
        }
    }
    private void zipFile(ZipOutputStream zip, File file, String name) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(file)) { copy(in, zip); }
        zip.closeEntry();
    }
    public void contacts() throws Exception {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) throw new IOException("Allow contacts access first");
        File file = exportFile("contacts-", ".vcf");
        int count = 0;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file)); Cursor cur = ctx.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
            new String[]{ContactsContract.Contacts.LOOKUP_KEY}, null, null, null)) {
            if (cur != null) while (cur.moveToNext()) {
                Uri vcard = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, cur.getString(0));
                try (InputStream in = ctx.getContentResolver().openInputStream(vcard)) {
                    if (in != null) { copy(in, out); out.write('\n'); count++; }
                }
            }
        } catch (Exception e) { file.delete(); throw e; }
        if (count == 0) { file.delete(); throw new IOException("No contacts found"); }
        add(fileSource(file, "Contacts/contacts-" + System.currentTimeMillis() + ".vcf", "contacts"));
        state.note("Prepared " + count + " contacts");
    }
    private File exportFile(String prefix, String suffix) throws IOException {
        File dir = new File(ctx.getCacheDir(), "exports");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not create export folder");
        if (dir.getUsableSpace() < 16777216) throw new IOException("Free at least 16 MB to prepare this export");
        return File.createTempFile(Paths.name(prefix), suffix, dir);
    }
    private void copy(InputStream in, OutputStream out) throws IOException {
        byte[] bytes = new byte[131072];
        int n;
        while ((n = in.read(bytes)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
            out.write(bytes, 0, n);
            if (ctx.getCacheDir().getUsableSpace() < 10485760) throw new IOException("Storage is full");
        }
    }
}
