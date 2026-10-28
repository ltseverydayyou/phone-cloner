package com.vyperia.phonecloner;

import android.content.Intent;
import android.provider.Settings;

/** Account authentication and cloud access stay in Android's trusted system UI. */
public final class GoogleSupport {
    private GoogleSupport() {}
    public static Intent addAccount() {
        return new Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, new String[]{"com.google"});
    }
    public static Intent sync() {
        return new Intent(Settings.ACTION_SYNC_SETTINGS).putExtra(Settings.EXTRA_ACCOUNT_TYPES, new String[]{"com.google"});
    }
    public static Intent files() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).putExtra(Intent.EXTRA_LOCAL_ONLY, false)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }
}
