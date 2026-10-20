package com.vyperia.phonecloner;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.*;
import java.util.zip.*;

public final class AppInstaller {
    private AppInstaller() {}
    public static void install(Context ctx, File file) throws Exception {
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            int count = 0;
            if (file.getName().endsWith(".apks")) {
                try (ZipFile zip = new ZipFile(file)) {
                    if (zip.getEntry("base.apk") == null) throw new IOException("This app bundle has no base APK");
                    java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        if (entry.isDirectory() || !entry.getName().endsWith(".apk")) continue;
                        if (!entry.getName().matches("(base|split_[0-9]+)\\.apk") || ++count > 500) throw new IOException("Unsupported app bundle");
                        if (entry.getSize() < 0 || entry.getSize() > 8L * 1024 * 1024 * 1024) throw new IOException("Invalid APK size");
                        try (InputStream in = zip.getInputStream(entry); OutputStream out = session.openWrite(entry.getName(), 0, entry.getSize())) {
                            copy(in, out); session.fsync(out);
                        }
                    }
                }
            } else {
                try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("base.apk", 0, file.length())) {
                    copy(in, out); session.fsync(out);
                }
            }
            Intent callback = new Intent(ctx, InstallResult.class);
            PendingIntent pending = PendingIntent.getBroadcast(ctx, id, callback, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pending.getIntentSender()); committed = true;
        } finally { if (!committed) installer.abandonSession(id); }
    }
    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] bytes = new byte[131072]; int read;
        while ((read = in.read(bytes)) != -1) out.write(bytes, 0, read);
    }
}
