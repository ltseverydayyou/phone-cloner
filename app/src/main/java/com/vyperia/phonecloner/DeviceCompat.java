package com.vyperia.phonecloner;

import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import org.json.JSONObject;

/** Capabilities vary across phones, tablets, TV boxes and vendor firmware. */
final class DeviceCompat {
    private DeviceCompat() {}
    static boolean tvEdition() { return "tv".equals(BuildConfig.FLAVOR); }
    static String publicDownloadPath() { return tvEdition() ? "Download/Vyperia Phone Cloner TV" : "Download/Vyperia Phone Cloner"; }
    static boolean tv(Context context) {
        if (tvEdition()) return true;
        UiModeManager manager = context.getSystemService(UiModeManager.class);
        return (manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION)
            || context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            || context.getPackageManager().hasSystemFeature("android.software.leanback_only");
    }
    static boolean camera(Context context) {
        // Scanner uses a built-in portrait rear camera; no assumption about TV webcam support.
        return !tv(context) && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA);
    }
    static boolean bluetooth(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH);
    }
    static boolean wifi(Context context) {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI);
    }
    static boolean handles(Context context, Intent intent) {
        return intent.resolveActivity(context.getPackageManager()) != null;
    }
    static Intent getContent() {
        return new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    static Intent folder() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }
    static Intent save(String mime, String name) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime == null ? "application/octet-stream" : mime)
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name);
    }
    static JSONObject snapshot(Context context) throws Exception {
        return new JSONObject().put("tv", tv(context)).put("tvEdition", tvEdition()).put("camera", camera(context))
            .put("bluetooth", bluetooth(context)).put("directWifi", wifi(context))
            .put("filePicker", handles(context,GoogleSupport.files()) || handles(context,getContent()))
            .put("cloudPicker",!tv(context) && handles(context,GoogleSupport.files()))
            .put("folderPicker", handles(context,folder()))
            .put("contacts", !tv(context))
            .put("sdk", Build.VERSION.SDK_INT);
    }
}
