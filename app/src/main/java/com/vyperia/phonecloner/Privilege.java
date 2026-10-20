package com.vyperia.phonecloner;

import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import rikka.shizuku.Shizuku;

public final class Privilege {
    private static IFileAccess access;
    private static Shizuku.UserServiceArgs args;
    private static ServiceConnection conn;
    private static boolean binding;
    private Privilege() {}
    public static boolean granted() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable e) { return false; }
    }
    public static boolean running() {
        try { return Shizuku.pingBinder(); } catch (Throwable e) { return false; }
    }
    public static synchronized IFileAccess get() {
        return access != null && access.asBinder().isBinderAlive() ? access : null;
    }
    public static synchronized void bind(Context ctx) {
        if (!granted() || get() != null || binding) return;
        binding = true;
        args = new Shizuku.UserServiceArgs(new ComponentName(ctx, RemoteFiles.class))
            .daemon(false).processNameSuffix("files").debuggable(false).version(BuildConfig.VERSION_CODE);
        conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                synchronized (Privilege.class) { access = IFileAccess.Stub.asInterface(binder); binding = false; }
                AppState.get(ctx).note("Shizuku file access connected");
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                synchronized (Privilege.class) { access = null; binding = false; }
            }
        };
        try { Shizuku.bindUserService(args, conn); }
        catch (Throwable e) { binding = false; AppState.get(ctx).note("Shizuku: " + e.getMessage()); }
    }
    public static synchronized void close() {
        try { if (args != null && conn != null) Shizuku.unbindUserService(args, conn, true); }
        catch (Throwable ignored) {}
        access = null; args = null; conn = null; binding = false;
    }
}
