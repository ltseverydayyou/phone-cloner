package com.vyperia.phonecloner;

import org.junit.Test;
import static org.junit.Assert.*;

public class AccountProviderRulesTest {
    @Test public void standardGoogleAndMicrogAccountTypesWorkWithEitherImplementation() {
        assertTrue(AccountProviderRules.matches("com.google", "com.google.android.gms", "Google Play services"));
        assertTrue(AccountProviderRules.matches("com.google", "com.google.android.gms", "microG Services"));
        assertTrue(AccountProviderRules.matches("com.google", "org.custom.gms", "Custom services"));
    }
    @Test public void renamedMicrogForksAreRecognizedWithoutHardcodingOnlyOnePackage() {
        assertTrue(AccountProviderRules.matches("app.revanced", "app.revanced.android.gms", "GmsCore"));
        assertTrue(AccountProviderRules.matches("com.mgoogle", "com.mgoogle.android.gms", "Services"));
        assertTrue(AccountProviderRules.matches("org.custom.account", "org.custom.microg", "Services"));
        assertTrue(AccountProviderRules.matches("org.custom.account", "org.custom.gms", "microG Services"));
        assertTrue(AccountProviderRules.matches("org.custom.account", "app.rvx.android.gms", "GmsCore"));
    }
    @Test public void unrelatedAuthenticatorsAreNotPresentedAsGoogleProviders() {
        assertFalse(AccountProviderRules.matches("com.example.cloud", "com.example.cloud", "Cloud account"));
        assertFalse(AccountProviderRules.matches("com.microsoft.account", "com.microsoft.skydrive", "OneDrive"));
        assertFalse(AccountProviderRules.matches("com.example.googlebackup", "com.example.backup", "Google backup helper"));
    }
    @Test public void HelpersWithoutAnAuthenticatorAreNotTreatedAsSignInProviders() {
        assertFalse(AccountProviderRules.matches("", "org.microg.gsf", "microG Framework Proxy"));
        assertFalse(AccountProviderRules.matches(null, "org.microg.companion", "microG Companion"));
        assertFalse(AccountProviderRules.matches("com.example", null, null));
    }
}
