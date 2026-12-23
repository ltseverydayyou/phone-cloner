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
        default void reused(long count) {}
    }
    interface StoreFactory { TransferStore open(String id, JSONArray manifest) throws Exception; }
    private static final Set<String> KINDS = new HashSet<>(Arrays.asList("file", "storage", "app", "appdata", "contacts"));
    private static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private Transfer() {}
    private static JSONObject read(Wire wire, String type) throws Exception {
        JSONObject row = new JSONObject(wire.text());
        if (row.has("error")) throw new IOException(row.getString("error"));
        if (!type.equals(row.optString("type"))) throw new IOException("Unexpected transfer response");
        return row;
    }
    private static void send(Wire wire, String type) throws Exception { wire.text(new JSONObject().put("type", type).toString()); }

    public static int send(Context ctx, Wire wire, List<Source> rows, String id, String name, Progress progress) throws Exception {
        return send(ctx, wire, rows, id, name, progress, Wire.MAX);
    }
    public static int send(Context ctx, Wire wire, List<Source> rows, String id, String name, Progress progress, int chunkSize) throws Exception {
        if (chunkSize < 1024 || chunkSize > Wire.MAX) throw new IOException("Invalid transfer buffer");
        if (rows.isEmpty() || rows.size() > 50000) throw new IOException("Choose between 1 and 50,000 files");
        wire.textBuffered(new JSONObject().put("type", "manifest").put("id", id).put("count", rows.size()).put("name", name).put("resume", 1).put("fastResume", 1).toString());
        // A manifest page can contain long UTF-8 filenames; count bytes as well
        // as rows so a page never exceeds the legacy record-size limit.
        final String pageStart = "{\"type\":\"entries\",\"files\":[";
        StringBuilder page = new StringBuilder(pageStart);
        int pageRows = 0, pageBytes = pageStart.length() + 2;
        for (Source row : rows) {
            String entry = row.json(false).toString();
            int entryBytes = entry.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (pageRows > 0 && (pageRows == 100 || pageBytes + entryBytes + 1 > Wire.MAX)) {
                wire.textBuffered(page.append("]}").toString());
                page = new StringBuilder(pageStart);
                pageRows = 0; pageBytes = pageStart.length() + 2;
            }
            if (entryBytes + pageBytes > Wire.MAX) throw new IOException("Manifest entry too large");
            if (pageRows++ > 0) { page.append(','); pageBytes++; }
            page.append(entry); pageBytes += entryBytes;
        }
        if (pageRows > 0) wire.textBuffered(page.append("]}").toString());
        wire.flush();
        JSONObject reply = read(wire, "accept");
        Set<String> kinds = new HashSet<>();
        JSONArray allowed = reply.getJSONArray("kinds");
        for (int i = 0; i < allowed.length(); i++) kinds.add(allowed.getString(i));
        long total = 0, done = 0;
        int count = 0, finished = 0;
        for (Source row : rows) if (kinds.contains(row.kind)) { total = Math.addExact(total, row.size); count++; }
        progress.begin(total, count);
        byte[] buffer = new byte[chunkSize];
        for (int i = 0; i < rows.size(); i++) {
            Source row = rows.get(i);
            if (!kinds.contains(row.kind)) continue;
            progress.file(row.path, finished);
            wire.text(new JSONObject().put("type", "file").put("index", i).toString());
            JSONObject ready = read(wire, "ready");
            if (ready.optBoolean("skip")) {
                progress.reused(row.size); done += row.size; progress.bytes(done); finished++; continue;
            }
            InputStream input = row.open(ctx);
            try {
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long offset = 0;
                if (ready.optInt("resume") == 1) {
                    long proposed = ready.getLong("offset");
                    if (proposed < 0 || proposed > row.size) throw new IOException("Invalid resume position");
                    String prefix = ready.getString("prefixSha256");
                    if (!prefix.matches("[a-f0-9]{64}")) throw new IOException("Invalid resume checksum");
                    if (proposed == 0 && ready.optBoolean("fastResume")) {
                        // Both peers negotiated fresh files; no empty-prefix round trip.
                        if (!EMPTY_SHA256.equals(prefix)) throw new IOException("Invalid empty resume checksum");
                    } else {
                        String actualPrefix = hashPrefix(input, proposed, hash, buffer);
                        if (actualPrefix.equals(prefix)) offset = proposed;
                        else { input.close(); input = row.open(ctx); hash.reset(); }
                        wire.text(new JSONObject().put("type", "resume").put("offset", offset).toString());
                    }
                }
                progress.reused(offset); done += offset; progress.bytes(done);
                long remaining = row.size - offset;
                while (remaining > 0) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Transfer cancelled");
                    int n = input.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                    if (n < 0) throw new IOException("File changed or ended early: " + row.path);
                    if (n == 0) continue;
                    hash.update(buffer, 0, n);
                    wire.writeBuffered(buffer, 0, n);
                    remaining -= n; done += n; progress.bytes(done);
                }
                if (input.read() != -1) throw new IOException("File grew after selection; add it again: " + row.path);
                wire.text(new JSONObject().put("type", "checksum").put("sha256", Paths.hex(hash.digest())).toString());
                read(wire, "verified");
                finished++;
            } finally { input.close(); }
        }
        send(wire, "done");
        read(wire, "done");
        progress.file("Transfer complete", finished);
        return finished;
    }

    private static String hashPrefix(InputStream input, long count, MessageDigest hash, byte[] buffer) throws Exception {
        MessageDigest prefix = MessageDigest.getInstance("SHA-256");
        while (count > 0) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Transfer cancelled");
            int n = input.read(buffer, 0, (int)Math.min(buffer.length, count));
            if (n < 0) throw new IOException("Source changed while resuming");
            if (n == 0) continue;
            hash.update(buffer, 0, n); prefix.update(buffer, 0, n); count -= n;
        }
        return Paths.hex(prefix.digest());
    }

    public static int receive(Context ctx, Wire wire, Approval approval, Progress progress) throws Exception {
        return receive(wire, approval, progress, (id, manifest) -> new TransferStore(ctx, id, manifest));
    }
    static int receive(Wire wire, Approval approval, Progress progress, StoreFactory stores) throws Exception {
        JSONObject hello = read(wire, "manifest");
        boolean resume = hello.optInt("resume") == 1;
        boolean fastResume = resume && hello.optInt("fastResume") == 1;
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
                if (TransferStore.reserved(path)) throw new IOException("Reserved transfer path");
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
        accepted = new HashSet<>(accepted);
        accepted.retainAll(KINDS);
        if (accepted.isEmpty()) throw new IOException("No supported file types selected");
        try (TransferStore store = stores.open(hello.getString("id"), rows)) {
            long total = 0, done = 0;
            int files = 0, finished = 0;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (accepted.contains(row.getString("kind"))) { total = Math.addExact(total, row.getLong("size")); files++; }
            }
            if (total > store.available() - 16 * 1024 * 1024) {
                long needed = 0;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    if (accepted.contains(row.getString("kind")) && !store.completed(i, row)) {
                        long partial = resume ? store.resumeSize(row.getString("path"), row.getLong("size")) : 0;
                        needed = Math.addExact(needed, row.getLong("size") - partial);
                    }
                }
                if (needed > store.available() - 16 * 1024 * 1024) throw new IOException("Not enough free space on this phone");
            }
            wire.text(new JSONObject().put("type", "accept").put("kinds", new JSONArray(accepted)).toString());
            progress.begin(total, files);
            byte[] hashBuffer = new byte[Wire.MAX + 16];
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (!accepted.contains(row.getString("kind"))) continue;
                if (read(wire, "file").getInt("index") != i) throw new IOException("File order mismatch");
                String path = row.getString("path");
                progress.file(path, finished);
                boolean skip = store.completed(i, row);
                if (skip) {
                    wire.text(new JSONObject().put("type", "ready").put("skip", true).toString());
                    progress.reused(row.getLong("size")); done += row.getLong("size"); progress.bytes(done); finished++; continue;
                }
                File partial = store.partial(path);
                boolean keepPartial = resume;
                try {
                    MessageDigest hash = MessageDigest.getInstance("SHA-256");
                    long offset = resume ? store.resumeSize(path, row.getLong("size")) : 0;
                    String prefixHash = EMPTY_SHA256;
                    if (offset > 0) try (InputStream prefix = new FileInputStream(partial)) { prefixHash = hashPrefix(prefix, offset, hash, hashBuffer); }
                    JSONObject ready = new JSONObject().put("type", "ready").put("skip", false);
                    if (resume) ready.put("resume", 1).put("offset", offset).put("prefixSha256", prefixHash);
                    boolean fresh = fastResume && offset == 0;
                    if (fresh) ready.put("fastResume", true);
                    wire.text(ready.toString());
                    if (resume && !fresh) {
                        long chosen = read(wire, "resume").getLong("offset");
                        if (chosen != 0 && chosen != offset) throw new IOException("Invalid resume response");
                        if (chosen == 0) { offset = 0; hash.reset(); }
                    }
                    progress.reused(offset); done += offset; progress.bytes(done);
                    long remaining = row.getLong("size") - offset;
                    try (FileOutputStream out = new FileOutputStream(partial, offset > 0)) {
                        while (remaining > 0) {
                            int length = wire.readInto(hashBuffer);
                            if (length > remaining) { keepPartial = false; throw new IOException("File size mismatch"); }
                            out.write(hashBuffer, 0, length); hash.update(hashBuffer, 0, length); remaining -= length;
                            done += length; progress.bytes(done);
                        }
                        out.getFD().sync();
                    }
                    String expected = read(wire, "checksum").getString("sha256");
                    String actual = Paths.hex(hash.digest());
                    if (!actual.equals(expected)) { keepPartial = false; throw new IOException("Checksum failed: " + path); }
                    store.commit(i, path, partial, actual, row.optLong("modified"));
                    keepPartial = false;
                    send(wire, "verified"); finished++;
                } finally { if (!keepPartial && partial.exists()) partial.delete(); }
            }
            read(wire, "done");
            // Persist the legacy-readable receipt before acknowledging completion.
            store.checkpoint();
            send(wire, "done");
            progress.file("Transfer complete", finished);
            return finished;
        }
    }
}
