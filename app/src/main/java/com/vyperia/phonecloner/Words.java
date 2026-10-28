package com.vyperia.phonecloner;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.*;

public final class Words {
    private static JSONObject words, greek;
    public static String language(Context ctx) {
        String saved = ctx.getSharedPreferences("prefs", 0).getString("language", "");
        if (saved.equals("bg") || saved.equals("en") || saved.equals("el")) return saved;
        String device = ctx.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return device.equals("bg") || device.equals("el") ? device : "en";
    }
    private static JSONObject load(Context ctx, String file) {
        try (InputStream in = ctx.getAssets().open(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[8192]; int n;
            while ((n = in.read(bytes)) != -1) out.write(bytes, 0, n);
            return new JSONObject(out.toString(StandardCharsets.UTF_8.name()));
        } catch (Exception error) { throw new IllegalStateException("Missing app translations", error); }
    }
    public static synchronized JSONObject all(Context ctx) {
        if (words == null) words = load(ctx, "words.json");
        return words;
    }
    private static synchronized JSONObject greek(Context ctx) {
        if (greek == null) greek = load(ctx, "words-el.json");
        return greek;
    }
    public static JSONObject catalog(Context ctx) {
        try { return new JSONObject().put("bg", all(ctx)).put("el", greek(ctx)); }
        catch (org.json.JSONException error) { throw new IllegalStateException("Missing app translations", error); }
    }
    public static String text(Context ctx, String value, Object... args) {
        String result = value;
        String language = language(ctx);
        if (language.equals("bg")) result = all(ctx).optString(value, value);
        else if (language.equals("el")) result = greek(ctx).optString(value, value);
        for (int i = 0; i < args.length; i++) result = result.replace("{" + i + "}", String.valueOf(args[i]));
        return result;
    }
    public static String message(Context ctx, String value) {
        if (value == null || value.isEmpty()) return "";
        String[] patterns = {"Sent (\\d+) files", "Received (\\d+) files", "Found (\\d+) files", "Preparing (.+)"};
        String[] keys = {"Sent {0} files", "Received {0} files", "Found {0} files", "Preparing {0}"};
        for (int i = 0; i < patterns.length; i++) {
            Matcher match = Pattern.compile(patterns[i]).matcher(value);
            if (match.matches()) return text(ctx, keys[i], match.group(1));
        }
        return text(ctx, value);
    }
    public static String friendly(Context ctx, String value) {
        if (value == null || value.isEmpty()) return "Something went wrong. Please try again.";
        if (all(ctx).has(value)) return value;
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.contains("space") || lower.contains("storage is full") || lower.contains("enospc")) return "There isn't enough free space. Free some space and try again.";
        if (lower.contains("permission") || lower.contains("eacces") || lower.contains("access denied")) return "This file can't be opened. Choose it again using Choose files.";
        if (lower.contains("no such file") || lower.contains("filenotfound") || lower.contains("source changed") || lower.contains("unavailable")) return "A selected file is no longer available. Remove it and choose it again.";
        if (lower.contains("pairing") || lower.contains("handshake") || lower.contains("tag mismatch")) return "The connection code didn't work. Scan the new phone's code again.";
        if (lower.contains("declined") || lower.contains("rejected")) return "The other phone declined this transfer.";
        if (lower.contains("expired")) return "The request expired. Start receiving again and scan the new code.";
        if (lower.contains("checksum") || lower.contains("hash")) return "A file didn't arrive correctly. Send the same selection again.";
        if (lower.contains("connect") || lower.contains("socket") || lower.contains("broken pipe") || lower.contains("timeout") || lower.contains("timed out") || lower.contains("end of") || lower.contains("eof")) return "The connection was lost. Check both phones and try again.";
        return "Couldn't finish this. Check the connection and try again.";
    }
}
