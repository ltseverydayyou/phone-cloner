package com.vyperia.phonecloner;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import android.util.LruCache;
import org.json.*;
import java.io.ByteArrayOutputStream;

public final class AppIcons {
    private static final LruCache<String, String> cache = new LruCache<>(160);
    public static synchronized JSONObject load(Context ctx, JSONArray ids) throws Exception {
        JSONObject result = new JSONObject();
        for (int i = 0; i < Math.min(ids.length(), 32); i++) {
            String id = ids.getString(i);
            String icon = cache.get(id);
            if (icon == null) {
                try {
                    Drawable drawable = ctx.getPackageManager().getApplicationIcon(id);
                    Bitmap bitmap = render(drawable);
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); bitmap.recycle();
                    icon = "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                    cache.put(id, icon);
                } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) { icon = ""; }
            }
            result.put(id, icon);
        }
        return result;
    }
    static Bitmap render(Drawable drawable) {
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Rect old = new Rect(drawable.getBounds());
        drawable.setBounds(0, 0, 96, 96);
        drawable.draw(new Canvas(bitmap));
        drawable.setBounds(old);
        return bitmap;
    }
}
