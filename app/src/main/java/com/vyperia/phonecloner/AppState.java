package com.vyperia.phonecloner;

import android.content.Context;
import android.os.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

public final class AppState {
    private static AppState instance;
    public final android.app.Application ctx;
    private final LinkedHashMap<String, Source> items = new LinkedHashMap<>();
    public final ExecutorService work = Executors.newSingleThreadExecutor();
    public volatile String status = "Ready when you are", detail = "", error = "", code = "", transport = "Wi-Fi";
    public volatile String directSsid = "", directPassword = "";
    public volatile boolean active, busy, receiving;
    public volatile boolean accountSelected;
    public volatile long done, total, started, reused;
    public volatile int finished, files;
    public volatile JSONArray pending;
    public volatile String sender = "";
    public volatile Set<String> accepted;
    public volatile CountDownLatch decision;
    private final ArrayDeque<String> notes = new ArrayDeque<>();
    private String batch = UUID.randomUUID().toString();
    private int skipped;
    private JSONArray cachedQueue, pendingSource, cachedPending;
    private long cachedBytes, cachedPendingBytes;

    public static synchronized AppState get(Context ctx) {
        if (instance == null) instance = new AppState(ctx.getApplicationContext());
        return instance;
    }
    private AppState(Context ctx) {
        this.ctx = (android.app.Application) ctx.getApplicationContext();
        try {
            File file = new File(ctx.getFilesDir(), "queue.json");
            if (file.isFile()) {
                JSONObject stored = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                batch = stored.getString("id");
                JSONArray rows = stored.getJSONArray("items");
                for (int i = 0; i < rows.length(); i++) {
                    Source source = Source.read(rows.getJSONObject(i));
                    items.put(source.mode + ":" + source.from, source);
                }
            }
        } catch (Exception e) { note("Saved selection could not be loaded"); }
    }
    public synchronized List<Source> sources() { return new ArrayList<>(items.values()); }
    public synchronized String batch() { return batch; }
    public synchronized void add(List<Source> rows, int skipped) throws Exception {
        if (active) throw new IOException("Stop the current transfer before changing the selection");
        HashSet<String> paths = new HashSet<>();
        for (Source old : items.values()) paths.add(old.path);
        for (Source row : rows) {
            String key = row.mode + ":" + row.from;
            if (items.containsKey(key)) continue;
            if (items.size() >= 50000) throw new IOException("Selection limit is 50,000 files; split larger copies into batches");
            String base = row.path;
            int suffix = 2;
            while (!paths.add(row.path)) {
                int slash = base.lastIndexOf('/');
                row.path = (slash < 0 ? "" : base.substring(0, slash + 1)) + "(" + suffix++ + ") " + base.substring(slash + 1);
            }
            items.put(key, row);
        }
        this.skipped += skipped;
        batch = UUID.randomUUID().toString();
        save();
        note("Selection updated: " + items.size() + " files" + (skipped > 0 ? "; " + skipped + " unavailable items skipped" : ""));
    }
    public synchronized void clear() {
        if (active) return;
        for (Source item : items.values()) {
            if (temporary(item)) new File(item.from).delete();
        }
        items.clear(); skipped = 0; batch = UUID.randomUUID().toString(); save();
        for (android.content.UriPermission grant : ctx.getContentResolver().getPersistedUriPermissions()) {
            try { ctx.getContentResolver().releasePersistableUriPermission(grant.getUri(), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException ignored) {}
        }
    }
    public synchronized void remove(int index) {
        if (active || busy || index < 0 || index >= items.size()) return;
        String key = new ArrayList<>(items.keySet()).get(index);
        Source row = items.remove(key);
        if (row != null && temporary(row)) new File(row.from).delete();
        batch = UUID.randomUUID().toString(); save();
    }
    private boolean temporary(Source row) {
        return row.mode.equals("file") && (row.from.startsWith(new File(ctx.getCacheDir(), "exports").getPath() + "/") || row.from.startsWith(new File(ctx.getFilesDir(), "shared").getPath() + "/"));
    }
    private void save() {
        cachedQueue = null;
        try {
            JSONArray rows = new JSONArray();
            for (Source source : items.values()) rows.put(source.json(true));
            File temp = new File(ctx.getFilesDir(), "queue.tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) { out.write(new JSONObject().put("id", batch).put("items", rows).toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
            if (!temp.renameTo(new File(ctx.getFilesDir(), "queue.json"))) throw new IOException("Could not save selection");
        } catch (Exception e) { error = "Selection could not be saved: " + e.getMessage(); }
    }
    public synchronized void note(String value) {
        if (notes.size() >= 60) notes.removeFirst();
        notes.addLast(value);
    }
    public void fail(Exception e) {
        String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        note(reason); error = Words.friendly(ctx, reason);
    }
    public synchronized JSONObject snapshot() throws Exception {
        // Selection is immutable while a transfer runs; avoid walking 50,000 entries
        // and allocating hundreds of JSON objects on every progress refresh.
        if (cachedQueue == null) {
            JSONArray rows = new JSONArray();
            long bytes = 0;int i = 0;
            for (Source source : items.values()) {
                bytes += source.size;
                if (i++ < 400) rows.put(source.json(false));
            }
            cachedQueue = rows;cachedBytes = bytes;
        }
        long elapsed = SystemClock.elapsedRealtime() - started;
        long speed = started > 0 && elapsed > 0 ? (long)(Math.max(0, done - reused) * 1000d / elapsed) : 0;
        long remaining = speed > 0 ? (long)Math.ceil(Math.max(0, total - done) / (double)speed) : -1;
        JSONObject out = new JSONObject().put("status", status).put("detail", detail).put("error", error)
            .put("active", active).put("busy", busy).put("receiving", receiving).put("code", code)
            .put("directSsid", directSsid).put("directPassword", directPassword)
            .put("speed", speed).put("remainingSeconds", remaining).put("reused", reused)
            .put("done", done).put("total", total).put("finished", finished).put("files", files)
            .put("transport", transport).put("queue", cachedQueue).put("count", items.size()).put("bytes", cachedBytes)
            .put("skipped", skipped).put("notes", new JSONArray(notes)).put("sender", sender)
            .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("version", BuildConfig.VERSION_NAME).put("tvEdition", DeviceCompat.tvEdition())
            .put("storage", Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager() : ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            .put("shizukuRunning", Privilege.running()).put("shizukuGranted", Privilege.granted()).put("shizukuReady", Privilege.get() != null)
            .put("shizukuEnabled", ctx.getSharedPreferences("prefs", 0).getBoolean("shizuku", false))
            .put("accountProviders", GoogleSupport.providerNames(ctx)).put("accountSelected", accountSelected)
            .put("language", Words.language(ctx)).put("languageMode", ctx.getSharedPreferences("prefs", 0).getString("language", "auto"))
            .put("keepAwake", ctx.getSharedPreferences("prefs", 0).getBoolean("keepAwake", false))
            .put("animations", ctx.getSharedPreferences("prefs", 0).getBoolean("animations", true))
            .put("bluetoothCompatibility", ctx.getSharedPreferences("prefs", 0).getBoolean("bluetoothCompatibility", false))
            .put("statusText", Words.message(ctx, status)).put("detailText", Words.message(ctx, detail))
            .put("errorText", error.isEmpty() ? "" : Words.text(ctx, Words.friendly(ctx, error)));
        JSONArray incoming = pending;
        if (incoming != null) {
            if (incoming != pendingSource) {
                JSONArray first = new JSONArray();long bytes = 0;
                for (int n = 0; n < incoming.length(); n++) {
                    JSONObject row = incoming.getJSONObject(n);
                    bytes += row.getLong("size");
                    if (n < 250) first.put(row);
                }
                pendingSource=incoming;cachedPending=first;cachedPendingBytes=bytes;
            }
            out.put("pending", cachedPending).put("pendingCount", incoming.length()).put("pendingBytes", cachedPendingBytes);
        } else {pendingSource=null;cachedPending=null;}
        return out;
    }
}
