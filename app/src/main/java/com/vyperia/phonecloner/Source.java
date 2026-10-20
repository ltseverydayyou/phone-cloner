package com.vyperia.phonecloner;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import org.json.*;
import java.io.*;

public final class Source {
    public String from, path, kind, mode;
    public long size, modified;
    public Source(String from, String path, String kind, String mode, long size, long modified) throws Exception {
        this.from = from; this.path = Paths.clean(path); this.kind = kind;
        this.mode = mode; this.size = size; this.modified = modified;
        if (size < 0) throw new IOException("Unknown file size");
    }
    public JSONObject json(boolean local) throws JSONException {
        JSONObject out = new JSONObject().put("path", path).put("kind", kind).put("size", size).put("modified", modified);
        if (local) out.put("from", from).put("mode", mode);
        return out;
    }
    public static Source read(JSONObject out) throws Exception {
        return new Source(out.getString("from"), out.getString("path"), out.getString("kind"), out.getString("mode"), out.getLong("size"), out.optLong("modified"));
    }
    public InputStream open(Context ctx) throws Exception {
        if (mode.equals("uri")) {
            InputStream input = ctx.getContentResolver().openInputStream(Uri.parse(from));
            if (input == null) throw new IOException("File is no longer available: " + path);
            return input;
        }
        if (mode.equals("remote")) {
            IFileAccess service = Privilege.get();
            if (service == null) throw new IOException("Reconnect Shizuku before sending " + path);
            ParcelFileDescriptor fd = service.open(from);
            if (fd == null) throw new IOException("Android denied access to " + path);
            return new ParcelFileDescriptor.AutoCloseInputStream(fd);
        }
        File file = new File(from);
        if (!file.isFile() || file.length() != size || (modified != 0 && file.lastModified() != modified)) throw new IOException("File changed; add it again: " + path);
        return new FileInputStream(file);
    }
}
