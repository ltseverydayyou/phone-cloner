package com.vyperia.phonecloner;

import org.json.JSONObject;
import org.junit.Test;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;
import static org.junit.Assert.*;

public class LocalizationTest {
    private JSONObject read(String name) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(new File("src/main/assets", name).toPath()), StandardCharsets.UTF_8));
    }
    private Set<String> keys(JSONObject value) {
        Set<String> keys = new TreeSet<>();
        Iterator<String> iterator = value.keys();
        while (iterator.hasNext()) keys.add(iterator.next());
        return keys;
    }
    private List<String> placeholders(String value) {
        List<String> result = new ArrayList<>();
        Matcher matches = Pattern.compile("\\{\\d+\\}").matcher(value);
        while (matches.find()) result.add(matches.group());
        Collections.sort(result);
        return result;
    }
    @Test public void greekCoversEveryMessageAndPreservesFormattingArguments() throws Exception {
        JSONObject bg = read("words.json"), el = read("words-el.json");
        assertEquals(keys(bg), keys(el));
        for (String key : keys(bg)) {
            assertFalse(key, el.getString(key).trim().isEmpty());
            assertEquals(key, placeholders(key), placeholders(el.getString(key)));
            assertEquals(key, placeholders(key), placeholders(bg.getString(key)));
        }
        assertEquals("Ρυθμίσεις.", el.getString("Settings."));
        assertEquals("Επαφές", el.getString("Contacts"));
    }
    @Test public void greekIsTranslatedAcrossControlsAndConnectionErrors() throws Exception {
        JSONObject el = read("words-el.json");
        Pattern greek = Pattern.compile("[\\u0370-\\u03ff\\u1f00-\\u1fff]");
        for (String key : keys(el)) assertTrue(key, greek.matcher(el.getString(key)).find());
        assertTrue(el.getString("Available providers: {0}").contains("{0}"));
        assertTrue(el.getString("Bluetooth connection timed out").contains("Bluetooth"));
    }
}
