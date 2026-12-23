package com.vyperia.phonecloner;

import org.junit.Test;
import static org.junit.Assert.*;

public class EditionTest {
    @Test public void editionHasIndependentVersionAndDataLocation() {
        if (DeviceCompat.tvEdition()) {
            assertEquals(1, BuildConfig.VERSION_CODE);
            assertTrue(BuildConfig.VERSION_NAME.startsWith("1.0.0"));
            assertTrue(BuildConfig.APPLICATION_ID.equals("com.vyperia.phonecloner.tv") || BuildConfig.APPLICATION_ID.equals("com.vyperia.phonecloner.tv.debug"));
            assertEquals("Download/Vyperia Phone Cloner TV",DeviceCompat.publicDownloadPath());
        } else {
            assertEquals("phone",BuildConfig.FLAVOR);
            assertEquals(7, BuildConfig.VERSION_CODE);
            assertTrue(BuildConfig.VERSION_NAME.startsWith("1.4.0"));
            assertTrue(BuildConfig.APPLICATION_ID.equals("com.vyperia.phonecloner") || BuildConfig.APPLICATION_ID.equals("com.vyperia.phonecloner.debug"));
            assertEquals("Download/Vyperia Phone Cloner",DeviceCompat.publicDownloadPath());
        }
    }
}
