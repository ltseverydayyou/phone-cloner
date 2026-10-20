package com.vyperia.phonecloner;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

public final class Transfer {
    public interface Approval { Set<String> choose(String sender, JSONArray rows) throws Exception; }
    public interface Progress {
        void begin(long bytes, int files);
        void file(String name, int completed);
        void bytes(long count);
    }
    private static final Set<String> KINDS = new HashSet<>(Arrays.asList("file", "storage", "app", "appdata", "contacts"));
    private Transfer() {}
    private static JSONObject read(Wire wire, String type) throws Exception {
        JSONObject row = new JSONObject(wire.text());
        if (row.has("error")) throw new IOException(row.getString("error"));
        if (!type.equals(row.optString("type"))) throw new IOException("Unexpected transfer response");
        return row;
    }
    private static void send(Wire wire, String type) throws Exception { wire.text(new JSONObject().put("type", type).toString()); }

    public static int send(Context ctx, Wire wire, List<Source> rows, String id, String name, Progress progress) throws Exception {
        if (rows.isEmpty() || rows.size() > 50000) throw new IOException("Choose between 1 and 50,000 files");
        wire.text(new JSONObject().put("type", "manifest").put("id", id).put("count", rows.size()).put("name", name).toString());
        for (int start = 0; start < rows.size(); start += 100) {
            JSONArray batch = new JSONArray();
            for (int i = start; i < Math.min(rows.size(), start + 100); i++) batch.put(rows.get(i).json(false));
            wire.text(new JSONObject().put("type", "entries").put("files", batch).toString());
        }
        JSONObject reply = read(wire, "accept");
        Set<String> kinds = new HashSet<>();
        JSONArray allowed = reply.getJSONArray("kinds");
        for (int i = 0; i < allowed.length(); i++) kinds.add(allowed.getString(i));
        long total = 0, done = 0;
        int count = 0, finished = 0;
        for (Source row : rows) if (kinds.contains(row.kind)) { total = Math.addExact(total, row.size); count++; }
        progress.begin(total, count);
        for (int i = 0; i < rows.size(); i++) {
            Source row = rows.get(i);
            if (!kinds.contains(row.kind)) continue;
            progress.file(row.path, finished);
            try (InputStream input = row.open(ctx)) {
                wire.text(new JSONObject().put("type", "file").put("index", i).toString());
                JSONObject ready = read(wire, "ready");
                if (ready.optBoolean("skip")) { done += row.size; progress.bytes(done); finished++; continue; }
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[131072];
                long remaining = row.size;
                while (remaining > 0) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Transfer cancelled");
                    int n = input.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                    if (n < 0) throw new IOException("File changed or ended early: " + row.path);
                    if (n == 0) continue;
                    hash.update(buffer, 0, n);
                    wire.write(n == buffer.length ? buffer : Arrays.copyOf(buffer, n));
                    remaining -= n; done += n; progress.bytes(done);
                }
                if (input.read() != -1) throw new IOException("File grew after selection; add it again: " + row.path);
                wire.text(new JSONObject().put("type", "checksum").put("sha256", Paths.hex(hash.digest())).toString());
                read(wire, "verified");
                finished++;
            }
        }
        send(wire, "done");
        read(wire, "done");
        progress.file("Transfer complete", finished);
        return finished;
    }

    public static int receive(Context ctx, Wire wire, Approval approval, Progress progress) throws Exception {
        JSONObject hello = read(wire, "manifest");
        int count = hello.getInt("count");
        if (count < 1 || count > 50000) throw new IOException("Invalid file count");
        JSONArray rows = new JSONArray();
        Set<String> paths = new HashSet<>();
        while (rows.length() < count) {
            JSONArray batch = read(wire, "entries").getJSONArray("files");
            if (batch.length() < 1 || batch.length() > 100 || rows.length() + batch.length() > count) throw new IOException("Invalid manifest page");
            for (int i = 0; i < batch.length(); i++) {
                JSONObject row = batch.getJSONObject(i);
                String path = Paths.clean(row.getString("path"));
                if (!paths.add(path.toLowerCase(Locale.ROOT))) throw new IOException("Duplicate destination path");
                long size = row.getLong("size");
                if (size < 0 || size > 8L * 1024 * 1024 * 1024 * 1024 || !KINDS.contains(row.getString("kind"))) throw new IOException("Unsupported file entry");
                rows.put(row);
            }
        }
        String sender = hello.optString("name", "Another phone");
        if (sender.length() > 120) sender = sender.substring(0, 120);
        Set<String> accepted = approval.choose(sender, rows);
        if (accepted == null || accepted.isEmpty()) throw new IOException("Transfer declined on the receiving phone");
        accepted.retainAll(KINDS);
        TransferStore store = new TransferStore(ctx, hello.getString("id"), rows);
        long total = 0, done = 0;
        int files = 0, finished = 0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (accepted.contains(row.getString("kind"))) { total = Math.addExact(total, row.getLong("size")); files++; }
        }
        File root = TransferStore.root(ctx);
        if (total > root.getUsableSpace() - 16 * 1024 * 1024) {
            long needed = 0;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (accepted.contains(row.getString("kind")) && !store.completed(i, row)) needed = Math.addExact(needed, row.getLong("size"));
            }
            if (needed > root.getUsableSpace() - 16 * 1024 * 1024) throw new IOException("Not enough free space on this phone");
        }
        wire.text(new JSONObject().put("type", "accept").put("kinds", new JSONArray(accepted)).toString());
        progress.begin(total, files);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!accepted.contains(row.getString("kind"))) continue;
            if (read(wire, "file").getInt("index") != i) throw new IOException("File order mismatch");
            String path = row.getString("path");
            progress.file(path, finished);
            boolean skip = store.completed(i, row);
            wire.text(new JSONObject().put("type", "ready").put("skip", skip).toString());
            if (skip) { done += row.getLong("size"); progress.bytes(done); finished++; continue; }
            File partial = store.partial(path);
            try {
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long remaining = row.getLong("size");
                try (FileOutputStream out = new FileOutputStream(partial)) {
                    while (remaining > 0) {
                        byte[] bytes = wire.read();
                        if (bytes.length > remaining) throw new IOException("File size mismatch");
                        out.write(bytes); hash.update(bytes); remaining -= bytes.length;
                        done += bytes.length; progress.bytes(done);
                    }
                    out.getFD().sync();
                }
                String expected = read(wire, "checksum").getString("sha256");
                String actual = Paths.hex(hash.digest());
                if (!actual.equals(expected)) throw new IOException("Checksum failed: " + path);
                store.commit(i, path, partial, actual, row.optLong("modified"));
                send(wire, "verified"); finished++;
            } finally { if (partial.exists()) partial.delete(); }
        }
        read(wire, "done");
        send(wire, "done");
        progress.file("Transfer complete", finished);
        return finished;
    }
}
