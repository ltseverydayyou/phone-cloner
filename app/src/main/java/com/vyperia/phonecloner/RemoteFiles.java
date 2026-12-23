package com.vyperia.phonecloner;

import android.content.Context;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import org.json.*;
import java.io.*;
import java.util.*;

public final class RemoteFiles extends IFileAccess.Stub {
    private final File root = Environment.getExternalStorageDirectory();
    public RemoteFiles() {}
    public RemoteFiles(Context context) {}

    private File allowed(String path) throws IOException {
        File file = new File(path).getCanonicalFile();
        String base = root.getCanonicalPath();
        if (!file.getPath().equals(base) && !file.getPath().startsWith(base + "/")) throw new IOException("Only shared storage is supported");
        return file;
    }

    @Override public String list(String path, int offset) {
        JSONObject result = new JSONObject();
        try {
            File folder = allowed(path);
            File[] files = folder.listFiles();
            if (files == null) throw new IOException("Android denied access to this folder");
            if (offset < 0 || offset > files.length) throw new IOException("Invalid folder page");
            Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            JSONArray rows = new JSONArray();
            for (int i = offset; i < Math.min(files.length, offset + 200); i++) {
                File file = files[i];
                File safe = allowed(file.getPath());
                JSONObject row = new JSONObject();
                row.put("name", file.getName()).put("path", safe.getPath()).put("dir", safe.isDirectory());
                row.put("size", safe.length()).put("modified", safe.lastModified());
                rows.put(row);
            }
            result.put("files", rows).put("total", files.length);
        } catch (Exception e) { try { result.put("error", e.getMessage()); } catch (JSONException ignored) {} }
        return result.toString();
    }

    @Override public ParcelFileDescriptor open(String path) {
        try {
            File file = allowed(path);
            if (!file.isFile()) return null;
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception e) { return null; }
    }

    @Override public String restore(String from, String to) {
        try {
            File source = allowed(from);
            File target = allowed(to);
            String dest = target.getPath();
            String data = new File(root, "Android/data").getCanonicalPath() + "/";
            String obb = new File(root, "Android/obb").getCanonicalPath() + "/";
            if (!dest.startsWith(data) && !dest.startsWith(obb)) throw new IOException("Restore only supports Android/data and Android/obb");
            String src = source.getPath();
            String downloads = new File(root, DeviceCompat.publicDownloadPath()).getCanonicalPath() + "/";
            String fallback = new File(root, "Android/data/" + BuildConfig.APPLICATION_ID + "/files").getCanonicalPath() + "/";
            if (!src.startsWith(downloads) && !src.startsWith(fallback)) throw new IOException("Choose a received backup");
            if (!source.isFile() || target.exists()) throw new IOException("Source missing or destination already exists; existing data is kept");
            File parent = target.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Destination is not writable on this Android version");
            File partial = new File(parent, ".vpc-" + UUID.randomUUID() + ".part");
            try {
                try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(partial)) {
                    byte[] bytes = new byte[131072];
                    int read;
                    while ((read = in.read(bytes)) != -1) out.write(bytes, 0, read);
                }
                if (!partial.renameTo(target)) throw new IOException("Could not finish restoring file");
            } finally { if (partial.exists()) partial.delete(); }
            return "ok";
        } catch (Exception e) { return e.getMessage() == null ? "Android denied restore" : e.getMessage(); }
    }

    @Override public void destroy() { System.exit(0); }
}
