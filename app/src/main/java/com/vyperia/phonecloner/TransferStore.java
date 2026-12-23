package com.vyperia.phonecloner;

import android.content.Context;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

public final class TransferStore implements AutoCloseable {
    private static final String PARTS = ".vpc-partials";
    private final File folder, receipt, journal;
    private final String fingerprint;
    private JSONObject hashes;
    private boolean dirty;
    public TransferStore(Context ctx, String id, JSONArray manifest) throws Exception {
        this(root(ctx), new File(ctx.getFilesDir(), "receipts"), id, manifest);
    }
    TransferStore(File root, File receipts, String id, JSONArray manifest) throws Exception {
        if (!id.matches("[a-fA-F0-9-]{36}")) throw new IOException("Invalid transfer ID");
        folder = Paths.inside(root, id);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Receive folder is not writable");
        if (!receipts.isDirectory() && !receipts.mkdirs()) throw new IOException("Cannot create transfer receipt");
        receipt = new File(receipts, id + ".json");
        journal = new File(receipt.getPath() + ".journal");
        fingerprint = Paths.hex(MessageDigest.getInstance("SHA-256").digest(manifest.toString().getBytes(StandardCharsets.UTF_8)));
        if (receipt.isFile()) {
            JSONObject saved = new JSONObject(new String(Files.readAllBytes(receipt.toPath()), StandardCharsets.UTF_8));
            if (!fingerprint.equals(saved.getString("manifest"))) throw new IOException("This transfer ID belongs to a different selection");
            hashes = saved;
        } else {
            hashes = new JSONObject().put("manifest", fingerprint);
            saveReceipt();
        }
        // Durable append entries survive abrupt application death. completed()
        // still checks the saved file's digest before reporting it as reusable.
        if (journal.isFile()) {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(journal), StandardCharsets.US_ASCII))) {
                String line;
                while ((line = in.readLine()) != null) {
                    String[] entry = line.split(":", 3);
                    if (entry.length != 3 || !fingerprint.equals(entry[0]) || !entry[1].matches("[0-9]{1,5}")
                            || !entry[2].matches("[a-f0-9]{64}")) continue;
                    int index = Integer.parseInt(entry[1]);
                    if (index >= manifest.length()) continue;
                    hashes.put(String.valueOf(index), entry[2]); dirty = true;
                }
            }
        }
    }
    private static File appRoot(Context ctx) {
        File external = ctx.getExternalFilesDir(null);
        return new File(external == null ? ctx.getFilesDir() : external, "Received");
    }
    public static File root(Context ctx) {
        File external = Environment.getExternalStorageDirectory();
        boolean full = Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager() : ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        return full ? new File(external, DeviceCompat.publicDownloadPath()) : appRoot(ctx);
    }
    static boolean reserved(String path) { String lower = path.toLowerCase(Locale.ROOT); return lower.equals(PARTS) || lower.startsWith(PARTS + "/"); }
    public File target(String path) throws Exception {
        if (reserved(path)) throw new IOException("Reserved transfer path");
        return Paths.inside(folder, path);
    }
    long available() { return folder.getUsableSpace(); }
    public boolean completed(int index, JSONObject row) throws Exception {
        File file = target(row.getString("path"));
        String hash = hashes.optString(String.valueOf(index));
        return !hash.isEmpty() && file.isFile() && file.length() == row.getLong("size") && hash.equals(digest(file));
    }
    public File partial(String path) throws Exception {
        target(path);
        File dir = Paths.inside(folder, PARTS);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create receive folder");
        String name = Paths.hex(MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8))) + ".part";
        File partial = Paths.inside(dir, name);
        if (partial.exists() && !partial.isFile()) throw new IOException("Invalid partial file");
        return partial;
    }
    long resumeSize(String path, long size) throws Exception {
        File partial = partial(path);
        return partial.isFile() && partial.length() <= size ? partial.length() : 0;
    }
    private void saveReceipt() throws Exception {
        File temp = new File(receipt.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) { out.write(hashes.toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        try { Files.move(temp.toPath(), receipt.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temp.toPath(), receipt.toPath(), StandardCopyOption.REPLACE_EXISTING); }
    }
    private void record(int index, String hash) throws Exception {
        // Prefix a newline to separate an interrupted/torn prior append.
        String line = "\n" + fingerprint + ":" + index + ":" + hash + "\n";
        try (FileOutputStream out = new FileOutputStream(journal, true)) {
            out.write(line.getBytes(StandardCharsets.US_ASCII)); out.getFD().sync();
        }
        hashes.put(String.valueOf(index), hash); dirty = true;
    }
    void checkpoint() throws Exception {
        if (dirty || journal.isFile()) {
            saveReceipt();
            // The compacted receipt is already synced and atomically replaced.
            Files.deleteIfExists(journal.toPath());
            dirty = false;
        }
    }
    @Override public void close() throws Exception { checkpoint(); }
    public void commit(int index, String path, File partial, String hash, long modified) throws Exception {
        File file = target(path);
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create receive folder");
        File backup = null;
        if (file.exists()) {
            // Recover from a crash between destination rename and journal sync
            // without making an unnecessary duplicate backup of identical data.
            if (file.isFile() && file.length() == partial.length() && hash.equals(digest(file))) {
                if (!partial.delete()) throw new IOException("Could not remove duplicate partial");
                if (modified > 0) file.setLastModified(modified);
                record(index, hash);
                return;
            }
            backup = new File(parent, file.getName() + ".previous-" + UUID.randomUUID().toString().substring(0, 8));
            if (!file.renameTo(backup)) throw new IOException("Cannot preserve the existing file");
        }
        if (!partial.renameTo(file)) {
            if (backup != null && !file.exists()) backup.renameTo(file);
            throw new IOException("Could not finish saving file");
        }
        if (modified > 0) file.setLastModified(modified);
        record(index, hash);
    }
    public static String digest(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[131072]; int read;
            while ((read = in.read(bytes)) != -1) hash.update(bytes, 0, read);
        }
        return Paths.hex(hash.digest());
    }
    private static Set<File> roots(Context ctx) {
        return new LinkedHashSet<>(Arrays.asList(
            new File(Environment.getExternalStorageDirectory(), DeviceCompat.publicDownloadPath()),
            appRoot(ctx), new File(ctx.getFilesDir(), "Received")));
    }
    public static JSONArray received(Context ctx) throws Exception {
        ArrayList<File> rows = new ArrayList<>();
        for (File root : roots(ctx)) walk(root, rows, 0);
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
    public static int clearPartials(Context ctx) throws Exception { return clearPartials(roots(ctx)); }
    static int clearPartials(Collection<File> roots) throws Exception {
        int count = 0;
        for (File root : roots) {
            File[] batches = root.listFiles(); if (batches == null) continue;
            for (File batch : batches) {
                if (!batch.getName().matches("[a-fA-F0-9-]{36}") || !batch.isDirectory()) continue;
                File dir = Paths.inside(Paths.inside(root, batch.getName()), PARTS);
                File[] parts = dir.listFiles(); if (parts == null) continue;
                for (File part : parts) if (part.getName().matches("[a-f0-9]{64}\\.part") && part.isFile()) {
                    File safe = Paths.inside(dir, part.getName());
                    if (!safe.delete()) throw new IOException("Could not remove an unfinished copy");
                    count++;
                }
                dir.delete();
            }
        }
        return count;
    }
    public static File validReceived(Context ctx, String path) throws Exception {
        File file = new File(path).getCanonicalFile();
        if (!file.isFile() || file.getPath().contains("/" + PARTS + "/")) throw new IOException("Choose a received file");
        for (File root : roots(ctx)) if (file.getPath().startsWith(root.getCanonicalPath() + "/")) return file;
        throw new IOException("Choose a received file");
    }
}
