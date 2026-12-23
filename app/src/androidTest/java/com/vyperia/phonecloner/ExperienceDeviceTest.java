package com.vyperia.phonecloner;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExperienceDeviceTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private final Context ctx = inst.getTargetContext();
    private final AppState state = AppState.get(ctx);
    private final SharedPreferences prefs = ctx.getSharedPreferences("prefs", 0);
    private MainActivity activity;

    private void until(Callable<Boolean> condition) throws Exception {
        long end = SystemClock.elapsedRealtime() + 15000;
        while (!condition.call()) {
            if (SystemClock.elapsedRealtime() > end) fail("Timed out waiting for app");
            Thread.sleep(40);
        }
    }
    private String js(String code) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        inst.runOnMainSync(() -> {
            android.view.ViewGroup content = activity.findViewById(android.R.id.content);
            WebView web = (WebView)((android.view.ViewGroup)content.getChildAt(0)).getChildAt(0);
            web.evaluateJavascript(code, result::complete);
        });
        return result.get(5, TimeUnit.SECONDS);
    }
    private void launch(Intent intent) throws Exception {
        activity = (MainActivity)inst.startActivitySync(intent.setComponent(new ComponentName(ctx, MainActivity.class)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until(() -> "true".equals(js("!!window.Cloner")));
    }
    @After public void cleanup() throws Exception {
        if (activity != null) inst.runOnMainSync(activity::finish);
        state.active = false; state.busy = false; state.accountSelected = false; state.clear();
        prefs.edit().remove("language").remove("animations").remove("keepAwake").remove("bluetoothCompatibility").commit();
    }
    @Test public void iconsRenderAdaptiveVectorAndInstalledApps() throws Exception {
        Drawable adaptive = new AdaptiveIconDrawable(new ColorDrawable(Color.RED), new ColorDrawable(Color.GREEN));
        Bitmap bitmap = AppIcons.render(adaptive);
        assertEquals(96, bitmap.getWidth()); assertEquals(Color.GREEN, bitmap.getPixel(48, 48)); bitmap.recycle();
        Drawable vector = ctx.getDrawable(R.drawable.ic_launcher);
        bitmap = AppIcons.render(vector);
        int visible = 0;
        for (int y = 0; y < 96; y++) for (int x = 0; x < 96; x++) if (Color.alpha(bitmap.getPixel(x, y)) > 0) visible++;
        assertTrue(visible > 100); bitmap.recycle();
        JSONObject icons = AppIcons.load(ctx, new JSONArray().put(ctx.getPackageName()));
        byte[] png = android.util.Base64.decode(icons.getString(ctx.getPackageName()).split(",", 2)[1], android.util.Base64.DEFAULT);
        bitmap = BitmapFactory.decodeByteArray(png, 0, png.length);
        assertNotNull(bitmap); assertEquals(96, bitmap.getHeight()); bitmap.recycle();
        launch(new Intent());
        js("nav('apps')");
        until(() -> "true".equals(js("[...document.querySelectorAll('.app-icon')].some(i=>i.complete&&i.naturalWidth===96)")));
        assertEquals("true", js("[...document.querySelectorAll('.app-icon')].some(i=>i.complete&&i.naturalWidth===96)"));
    }
    @Test public void languageFollowsPhoneAndSwitchesInTheApp() throws Exception {
        prefs.edit().remove("language").commit();
        Configuration config = new Configuration(ctx.getResources().getConfiguration());
        config.setLocales(new LocaleList(Locale.forLanguageTag("bg-BG")));
        Context bg = ctx.createConfigurationContext(config);
        assertEquals("bg", Words.language(bg)); assertEquals("Файлове", Words.text(bg, "Files"));
        config.setLocales(new LocaleList(Locale.JAPAN));
        assertEquals("en", Words.language(ctx.createConfigurationContext(config)));
        config.setLocales(new LocaleList(Locale.forLanguageTag("el-GR")));
        assertEquals("el", Words.language(ctx.createConfigurationContext(config)));
        assertEquals("Ρυθμίσεις.", Words.text(ctx.createConfigurationContext(config), "Settings."));
        prefs.edit().putString("language", "en").commit();
        state.status = "Ready when you are";
        launch(new Intent());
        js("toggleLanguage()");
        until(() -> "bg".equals(Words.language(ctx)) && "\"bg\"".equals(js("document.documentElement.lang")));
        assertEquals("\"Настройки.\"", js("document.querySelector('#pane-settings h1').textContent"));
        assertEquals("Готово за прехвърляне", state.snapshot().getString("statusText"));
        js("toggleLanguage()");
        until(() -> "el".equals(Words.language(ctx)) && "\"Ρυθμίσεις.\"".equals(js("document.querySelector('#pane-settings h1').textContent")));
        assertEquals("Επαφές", Words.text(ctx, "Contacts"));
        js("toggleLanguage()");
        until(() -> "en".equals(Words.language(ctx)) && "\"Settings.\"".equals(js("document.querySelector('#pane-settings h1').textContent")));
        js("preference('animations',false)");
        until(() -> !prefs.getBoolean("animations", true));
        assertEquals("true", js("document.body.classList.contains('no-motion')"));
    }
    @Test public void shareChooserImportsSingleMultipleAndClipDataWithoutDuplicates() throws Exception {
        state.clear();
        for (String action : Arrays.asList(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            boolean found = ctx.getPackageManager().queryIntentActivities(new Intent(action).setType("image/jpeg"), PackageManager.MATCH_DEFAULT_ONLY)
                .stream().anyMatch(row -> row.activityInfo.packageName.equals(ctx.getPackageName()));
            assertTrue(found);
        }
        File folder = new File(TransferStore.root(ctx), UUID.randomUUID().toString()); assertTrue(folder.mkdirs());
        File a = new File(folder, "share-a.txt"), b = new File(folder, "share-b.txt"), c = new File(folder, "share-c.txt");
        Files.write(a.toPath(), "first shared file".getBytes()); Files.write(b.toPath(), "second shared file".getBytes()); Files.write(c.toPath(), "clip only".getBytes());
        try {
            Uri ua = ShareProvider.uri(ctx, a), ub = ShareProvider.uri(ctx, b), uc = ShareProvider.uri(ctx, c);
            Intent multiple = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, new ArrayList<>(Arrays.asList(ua, ub)));
            ClipData clip = ClipData.newRawUri("files", ua); clip.addItem(new ClipData.Item(uc)); multiple.setClipData(clip);
            launch(multiple);
            until(() -> !state.busy && state.sources().size() == 3);
            assertEquals("\"files\"", js("current"));
            for (Source source : state.sources()) {
                assertEquals("file", source.mode); assertTrue(source.from.startsWith(new File(ctx.getFilesDir(), "shared").getPath()));
            }
            assertTrue(a.delete()); assertTrue(b.delete()); assertTrue(c.delete());
            for (Source source : state.sources()) try (InputStream in = source.open(ctx)) { assertTrue(in.read() >= 0); }
            state.clear();
            Files.write(a.toPath(), "single shared file".getBytes());
            Intent single = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(ctx, a));
            inst.runOnMainSync(() -> activity.onNewIntent(single));
            until(() -> !state.busy && state.sources().size() == 1);
        } finally { a.delete(); b.delete(); c.delete(); folder.delete(); }
    }
    @Test public void googleUsesSystemScreensAndCompatibilityPreferenceIsIndependent() throws Exception {
        Intent picker = GoogleSupport.files();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
        assertFalse(picker.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, true));
        assertTrue((picker.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0);
        prefs.edit().putBoolean("keepAwake", false).putBoolean("bluetoothCompatibility", false).commit();
        launch(new Intent());
        js("nav('settings');preference('bluetoothCompatibility',true)");
        until(() -> prefs.getBoolean("bluetoothCompatibility", false));
        assertTrue(state.snapshot().getBoolean("bluetoothCompatibility"));
        assertEquals("true", js("document.querySelector('[data-setting=bluetoothCompatibility]').checked"));
        assertEquals("false", js("document.querySelector('[data-setting=keepAwake]').checked"));
    }

    @Test public void existingAccountUsesNativeChooserWithoutTokenRequest() throws Exception {
        String[] types = {"com.google", "app.revanced"};
        Intent picker = GoogleSupport.chooseAccountIntent(types, "Choose account");
        assertArrayEquals(types, picker.getStringArrayExtra("allowableAccountTypes"));
        assertNull(picker.getStringExtra("authTokenType"));
        assertNull(picker.getStringExtra(android.accounts.AccountManager.KEY_AUTHTOKEN));
        try {
            GoogleSupport.chooseAccountIntent(new String[0], "Choose account");
            fail("Missing providers must not fall through to an unfiltered chooser");
        } catch (IllegalArgumentException expected) {}
        assertFalse(GoogleSupport.selectedProvider(ctx, null));
        launch(new Intent());
        assertEquals("true", js("!!document.querySelector('#existingAccountBtn')"));
        js("nav('settings')");
        assertEquals("2", js("document.querySelectorAll('#googleCard button').length"));
        assertEquals("true", js("!!document.querySelector('#skipAccountBtn')"));
        assertEquals("false", js("Array.from(document.querySelectorAll('#googleCard button')).some(b=>/cloud|sync|provider/i.test(b.textContent))"));
        assertEquals("false", js("document.querySelector('#googleCard').textContent.includes('Account sync')"));
        // Cancellation leaves the optional step incomplete and never opens anything else.
        inst.runOnMainSync(() -> activity.onActivityResult(54, Activity.RESULT_CANCELED, null));
        assertFalse(state.accountSelected);
        String[] supported = GoogleSupport.accountTypes(ctx);
        if (supported.length > 0) {
            inst.runOnMainSync(() -> activity.onActivityResult(54, Activity.RESULT_OK,
                    new Intent().putExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE, supported[0])));
            assertTrue(state.accountSelected);
            until(() -> "true".equals(js("document.querySelector('#accountProviderStatus').textContent.length>0 && document.querySelector('#chooseAccountLabel').textContent===t('Choose another account')")));
            assertEquals("false", js("document.querySelector('#googleCard').textContent.includes('Choose cloud files')"));
        }
        js("document.querySelector('#skipAccountBtn').click()");
        assertEquals("\"transfer\"",js("current"));
        assertEquals("\"0 0 24 24\"", js("document.querySelector('#i-github').getAttribute('viewBox')"));
        assertEquals("0", js("document.querySelector('#i-github').querySelectorAll('circle').length"));
    }

    @Test public void sendButtonReportsErrorsAndSendsVerifiedFixture() throws Exception {
        prefs.edit().putString("language", "en").putBoolean("animations", false).commit();
        state.clear(); state.error = ""; state.status = "Ready when you are";
        launch(new Intent());
        until(() -> "true".equals(js("state.count===0")));
        js("Cloner.result('code','vpc1://127.0.0.1:1234/test');$('sendBtn').click()");
        assertEquals("true", js("$('sendFeedback').textContent.includes('Choose some files')"));
        File fixture = new File(ctx.getCacheDir(), "send-ui-fixture-" + UUID.randomUUID());
        byte[] expected = new byte[131071]; new Random(42).nextBytes(expected);
        Files.write(fixture.toPath(), expected);
        ExecutorService peer = Executors.newSingleThreadExecutor();
        String id = null;
        CountDownLatch awaitingApproval = new CountDownLatch(1), approve = new CountDownLatch(1);
        byte[] secret = Wire.random(32);
        String codeKey = android.util.Base64.encodeToString(secret, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        try {
            state.add(Collections.singletonList(Content.fileSource(fixture, "Files/send-ui-fixture.bin", "file")), 0);
            id = state.batch();
            until(() -> "true".equals(js("state.count===1")));
            js("$('pairCode').value='';$('sendBtn').click()");
            assertEquals("true", js("$('sendFeedback').textContent.includes('Scan or paste')"));
            int closedPort;
            try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { closedPort = closed.getLocalPort(); }
            String invalidCode = "vpc1://127.0.0.1:" + closedPort + "/" + codeKey;
            js("Cloner.result('code'," + JSONObject.quote(invalidCode) + ");$('sendBtn').click()");
            until(() -> !state.active && !state.error.isEmpty()
                    && "true".equals(js("!$('connectCard').classList.contains('hidden')&&!$('sendFeedback').classList.contains('hidden')&&!$('sendBtn').disabled&&$('sendFeedback').textContent.includes('Receiver')")));
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                server.setSoTimeout(15000);
                Future<Integer> received = peer.submit(() -> {
                    try (Socket socket = server.accept(); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), secret, false)) {
                        socket.setSoTimeout(15000);
                        return Transfer.receive(ctx, wire, (sender, rows) -> {
                            assertEquals(1, rows.length()); assertEquals(expected.length, rows.getJSONObject(0).getLong("size"));
                            awaitingApproval.countDown(); assertTrue(approve.await(15, TimeUnit.SECONDS));
                            return Collections.singleton("file");
                        }, new Transfer.Progress() {
                            public void begin(long bytes, int files) {}
                            public void file(String name, int complete) {}
                            public void bytes(long count) {}
                        });
                    }
                });
                String code = "vpc1://127.0.0.1:" + server.getLocalPort() + "/" + codeKey;
                js("Cloner.result('code'," + JSONObject.quote(code) + ");$('sendBtn').click()");
                assertTrue("Sender status: " + state.status + " / " + state.error, awaitingApproval.await(15, TimeUnit.SECONDS));
                until(() -> "true".equals(js("!$('progressCard').classList.contains('hidden')&&$('progressTitle').textContent.includes('Waiting for receiver approval')")));
                approve.countDown();
                assertEquals(1, (int)received.get(15, TimeUnit.SECONDS));
                until(() -> !state.active && "Sent 1 files".equals(state.status)
                        && "true".equals(js("!$('progressCard').classList.contains('hidden')&&$('progressTitle').textContent.includes('Sent 1 files')")));
                assertArrayEquals(expected, Files.readAllBytes(Paths.inside(new File(TransferStore.root(ctx), id), "Files/send-ui-fixture.bin").toPath()));
            }
        } finally {
            approve.countDown(); ctx.stopService(new Intent(ctx, TransferService.class));
            peer.shutdownNow(); fixture.delete();
            if (id != null) {
                File result = new File(TransferStore.root(ctx), id);
                new File(result, "Files/send-ui-fixture.bin").delete(); new File(result, "Files").delete(); result.delete();
                new File(ctx.getFilesDir(), "receipts/" + id + ".json").delete();
            }
            state.error = "";
        }
    }

    /** Optional LAN test against a real PC receiver; click the same UI button as a user. */
    @Test public void sendUiToExternalReceiver() throws Exception {
        String code = InstrumentationRegistry.getArguments().getString("peerCode", "");
        Assume.assumeTrue(!code.isEmpty());
        prefs.edit().putString("language", "en").putBoolean("animations", false).commit();
        state.clear(); state.error = ""; state.status = "Ready when you are";
        launch(new Intent());
        byte[] expected = "Vyperia Phone Cloner local QA fixture 2026-12-23\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        File fixture = new File(ctx.getCacheDir(), "send-ui-lan-qa.txt");
        Files.write(fixture.toPath(), expected);
        try {
            state.add(Collections.singletonList(Content.fileSource(fixture, "Files/send-ui-lan-qa.txt", "file")), 0);
            until(() -> "true".equals(js("state.count===1")));
            js("Cloner.result('code'," + JSONObject.quote(code) + ");$('sendBtn').click()");
            until(() -> (state.active && "Waiting for receiver approval".equals(state.status)) || !state.error.isEmpty());
            assertTrue(state.error, state.error.isEmpty());
            until(() -> !state.active);
            assertEquals(state.error, "Sent 1 files", state.status);
        } finally {
            ctx.stopService(new Intent(ctx, TransferService.class)); fixture.delete();
            state.error = "";
        }
    }

    @Test public void screenAwakeIsOptionalAndClearsWhenStopped() throws Exception {
        launch(new Intent());
        state.active = true;
        js("preference('keepAwake',true)");
        until(() -> prefs.getBoolean("keepAwake", false));
        inst.runOnMainSync(() -> {
            activity.updateAwake(); assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        });
        state.active = false;
        inst.runOnMainSync(() -> {
            activity.updateAwake(); assertEquals(0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
        state.active = true;
        js("preference('keepAwake',false)");
        until(() -> !prefs.getBoolean("keepAwake", true));
        inst.runOnMainSync(() -> {
            activity.updateAwake(); assertEquals(0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }
}
