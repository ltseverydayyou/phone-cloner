package com.vyperia.phonecloner;

import android.content.Context;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;

public final class TransferStore {
    private final File folder, receipt;
    private JSONObject hashes;
    public TransferStore(Context ctx, String id, JSONArray manifest) throws Exception {
        if (!id.matches("[a-fA-F0-9-]{36}")) throw new IOException("Invalid transfer ID");
        folder = new File(root(ctx), id);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Receive folder is not writable");
        File receipts = new File(ctx.getFilesDir(), "receipts");
        if (!receipts.isDirectory() && !receipts.mkdirs()) throw new IOException("Cannot create transfer receipt");
        receipt = new File(receipts, id + ".json");
        String fingerprint = Paths.hex(MessageDigest.getInstance("SHA-256").digest(manifest.toString().getBytes(StandardCharsets.UTF_8)));
        if (receipt.isFile()) {
            JSONObject saved = new JSONObject(new String(Files.readAllBytes(receipt.toPath()), StandardCharsets.UTF_8));
            if (!fingerprint.equals(saved.getString("manifest"))) throw new IOException("This transfer ID belongs to a different selection");
            hashes = saved;
        } else hashes = new JSONObject().put("manifest", fingerprint);
    }
    public static File root(Context ctx) {
        File external = Environment.getExternalStorageDirectory();
        boolean full = Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager() : ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        return full ? new File(external, "Download/Vyperia Phone Cloner") : new File(ctx.getExternalFilesDir(null), "Received");
    }
    public File target(String path) throws Exception { return Paths.inside(folder, path); }
    public boolean completed(int index, JSONObject row) throws Exception {
        File file = target(row.getString("path"));
        String hash = hashes.optString(String.valueOf(index));
        return !hash.isEmpty() && file.isFile() && file.length() == row.getLong("size") && hash.equals(digest(file));
    }
    public File partial(String path) throws Exception {
        File file = target(path);
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create receive folder");
        return File.createTempFile(".vpc-", ".part", parent);
    }
    public void commit(int index, String path, File partial, String hash, long modified) throws Exception {
        File file = target(path);
        if (file.exists()) {
            File backup = new File(file.getParentFile(), file.getName() + ".previous-" + UUID.randomUUID().toString().substring(0, 8));
            if (!file.renameTo(backup)) throw new IOException("Cannot preserve the existing file");
        }
        if (!partial.renameTo(file)) throw new IOException("Could not finish saving file");
        if (modified > 0) file.setLastModified(modified);
        hashes.put(String.valueOf(index), hash);
        File temp = new File(receipt.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) { out.write(hashes.toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        if (!temp.renameTo(receipt)) throw new IOException("Cannot save resume information");
    }
    public static String digest(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[131072]; int read;
            while ((read = in.read(bytes)) != -1) hash.update(bytes, 0, read);
        }
        return Paths.hex(hash.digest());
    }
    public static JSONArray received(Context ctx) throws Exception {
        ArrayList<File> rows = new ArrayList<>();
        File common = new File(Environment.getExternalStorageDirectory(), "Download/Vyperia Phone Cloner");
        File fallback = new File(ctx.getExternalFilesDir(null), "Received");
        walk(common, rows, 0); walk(fallback, rows, 0);
        rows.sort(Comparator.comparingLong(File::lastModified).reversed());
        JSONArray out = new JSONArray();
        for (File file : rows) out.put(new JSONObject().put("path", file.getPath()).put("name", file.getName()).put("size", file.length())
            .put("app", file.getName().endsWith(".apks") || file.getName().endsWith(".apk"))
            .put("appdata", file.getPath().contains("/App data/Android/")));
        return out;
    }
    private static void walk(File dir, List<File> rows, int depth) throws IOException {
        if (depth > 45 || rows.size() >= 2000) return;
        File[] files = dir.listFiles(); if (files == null) return;
        String base = dir.getCanonicalPath() + "/";
        for (File file : files) {
            if (rows.size() >= 2000) break;
            if (!file.getCanonicalPath().startsWith(base) || file.getName().startsWith(".vpc-")) continue;
            if (file.isDirectory()) walk(file, rows, depth + 1);
            else if (file.isFile()) rows.add(file);
        }
    }
    public static File validReceived(Context ctx, String path) throws Exception {
        File file = new File(path).getCanonicalFile();
        String common = new File(Environment.getExternalStorageDirectory(), "Download/Vyperia Phone Cloner").getCanonicalPath() + "/";
        String fallback = new File(ctx.getExternalFilesDir(null), "Received").getCanonicalPath() + "/";
        if ((!file.getPath().startsWith(common) && !file.getPath().startsWith(fallback)) || !file.isFile()) throw new IOException("Choose a received file");
        return file;
    }
}
