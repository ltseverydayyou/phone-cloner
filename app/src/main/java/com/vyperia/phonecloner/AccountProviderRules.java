package com.vyperia.phonecloner;

import java.util.Locale;

public final class AccountProviderRules {
    private AccountProviderRules() {}
    public static boolean matches(String type, String packageName, String label) {
        if (type == null || type.trim().isEmpty()) return false;
        if ("com.google".equals(type)) return true;
        String identity = (type + " " + safe(packageName) + " " + safe(label)).toLowerCase(Locale.ROOT);
        return identity.contains("microg") || identity.contains("mgoogle")
            || identity.contains("revanced") || identity.contains("app.rvx.android.gms");
    }
    private static String safe(String value) { return value == null ? "" : value; }
}
