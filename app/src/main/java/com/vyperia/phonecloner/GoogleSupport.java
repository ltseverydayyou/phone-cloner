package com.vyperia.phonecloner;

import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import org.json.JSONArray;
import java.util.*;

public final class GoogleSupport {
    public static final class Provider {
        public final String type, packageName, label;
        Provider(String type, String packageName, String label) {
            this.type = type; this.packageName = packageName; this.label = label;
        }
    }
    private static volatile List<Provider> cached;
    private GoogleSupport() {}
    public static synchronized void refresh(Context ctx) {
        ArrayList<Provider> found = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        PackageManager pm = ctx.getPackageManager();
        try {
            for (AuthenticatorDescription auth : AccountManager.get(ctx).getAuthenticatorTypes()) {
                String label = auth.packageName;
                try { label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(auth.packageName, 0))); }
                catch (PackageManager.NameNotFoundException | SecurityException ignored) {}
                if (AccountProviderRules.matches(auth.type, auth.packageName, label) && seen.add(auth.type)) {
                    found.add(new Provider(auth.type, auth.packageName, label));
                }
            }
        } catch (RuntimeException ignored) {}
        found.sort(Comparator.comparing(provider -> provider.label, String.CASE_INSENSITIVE_ORDER));
        cached = Collections.unmodifiableList(found);
    }
    public static List<Provider> providers(Context ctx) {
        if (cached == null) refresh(ctx);
        return cached;
    }
    public static String[] accountTypes(Context ctx) {
        List<Provider> values = providers(ctx);
        String[] types = new String[values.size()];
        for (int i = 0; i < types.length; i++) types[i] = values.get(i).type;
        return types;
    }
    public static JSONArray providerNames(Context ctx) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Provider provider : providers(ctx)) names.add(provider.label);
        return new JSONArray(names);
    }
    static Intent accountIntent(String action, String[] types) {
        Intent intent = new Intent(action);
        if (types.length > 0) intent.putExtra(Settings.EXTRA_ACCOUNT_TYPES, types);
        return intent;
    }
    public static Intent addAccount(Context ctx) { return accountIntent(Settings.ACTION_ADD_ACCOUNT, accountTypes(ctx)); }
    public static Intent allAccounts() { return new Intent(Settings.ACTION_ADD_ACCOUNT); }
    // Ask Android to display existing accounts. No enumeration, password prompts,
    // requested auth token type, or Google OAuth client credentials in this app.
    static Intent chooseAccountIntent(String[] types, String explanation) {
        if (types.length == 0) throw new IllegalArgumentException("No compatible account provider");
        return AccountManager.newChooseAccountIntent(null, null, types, explanation, null, null, null);
    }
    public static Intent chooseAccount(Context ctx, String explanation) {
        return chooseAccountIntent(accountTypes(ctx), explanation);
    }
    public static boolean selectedProvider(Context ctx, String type) {
        if (type == null) return false;
        for (String supported : accountTypes(ctx)) if (type.equals(supported)) return true;
        return false;
    }
    public static Intent sync(Context ctx) { return accountIntent(Settings.ACTION_SYNC_SETTINGS, accountTypes(ctx)); }
    public static Intent providerSettings(Context ctx, Provider provider) {
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(provider.packageName);
        return launch != null ? launch : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + provider.packageName));
    }
    public static Intent files() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).putExtra(Intent.EXTRA_LOCAL_ONLY, false)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }
}
