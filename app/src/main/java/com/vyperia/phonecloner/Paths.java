package com.vyperia.phonecloner;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public final class Paths {
    private Paths() {}
    public static String clean(String value) throws IOException {
        if (value == null || value.length() > 1024 || value.isEmpty() || value.startsWith("/") || value.indexOf('\\') >= 0 || value.indexOf(':') >= 0) throw new IOException("Invalid file path");
        for (String part : value.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.length() > 240) throw new IOException("Invalid file path");
            for (int i = 0; i < part.length(); i++) if (part.charAt(i) < 32 || part.charAt(i) == 127) throw new IOException("Invalid file name");
        }
        return value;
    }
    public static File inside(File root, String path) throws IOException {
        File file = new File(root, clean(path));
        if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) throw new IOException("Path leaves transfer folder");
        return file;
    }
    public static String name(String value) {
        String text = value == null ? "file" : value.replaceAll("[\\\\/:\\x00-\\x1F]", "_").trim();
        if (text.isEmpty() || text.equals(".") || text.equals("..")) text = "file";
        return text.substring(0, Math.min(180, text.length()));
    }
    public static String bytes(long size) {
        if (size < 1024) return size + " B";
        if (size < 1048576) return String.format(Locale.US, "%.1f KB", size / 1024d);
        if (size < 1073741824) return String.format(Locale.US, "%.1f MB", size / 1048576d);
        return String.format(Locale.US, "%.2f GB", size / 1073741824d);
    }
    public static String hex(byte[] data) {
        final char[] alphabet = "0123456789abcdef".toCharArray();
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int b = data[i] & 255;
            out[i * 2] = alphabet[b >>> 4];
            out[i * 2 + 1] = alphabet[b & 15];
        }
        return new String(out);
    }
}
