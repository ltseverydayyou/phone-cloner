package com.vyperia.phonecloner;

import android.content.*;
import android.content.pm.PackageInstaller;

public final class InstallResult extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        AppState state = AppState.get(ctx);
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { ctx.startActivity(confirm); } catch (Exception e) { state.fail(e); }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) state.note("App installed successfully");
        else state.fail(new java.io.IOException("Install: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
    }
}
