package com.vyperia.phonecloner;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.Callable;
import static org.junit.Assert.*;

/** Explicit two-device smoke test. Never automatically sends real files or accepts unknown previews. */
@RunWith(AndroidJUnit4.class)
public class CrossDeviceTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private final Context ctx = inst.getTargetContext();
    private final Bundle args = InstrumentationRegistry.getArguments();
    private final AppState state = AppState.get(ctx);
    private static final String NAME = "phone-cloner-qa.bin", PATH = "Files/" + NAME;
    private static final int SIZE = 1_048_699;
    private static byte[] fixture() {
        byte[] bytes = new byte[SIZE];
        new Random(123456).nextBytes(bytes);
        return bytes;
    }
    private void waitFor(Callable<Boolean> f, int seconds) throws Exception {
        long end = SystemClock.elapsedRealtime() + seconds * 1000L;
        while (!f.call()) {
            if (SystemClock.elapsedRealtime() > end) fail("Timed out: " + state.status + " / " + state.error);
            Thread.sleep(100);
        }
    }
    private void remove(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) remove(child);
        f.delete();
    }
    @Test public void actualNetworkPeer() throws Exception {
        String mode = args.getString("peerMode", "");
        Assume.assumeTrue(mode.equals("receiver") || mode.equals("sender"));
        String id = args.getString("peerId", "");
        assertEquals(UUID.fromString(id).toString(), id);
        File tmp = new File(ctx.getCacheDir(), "peer-qa-" + id);
        assertTrue(tmp.mkdirs());
        File result = new File(TransferStore.root(ctx), id);
        File rendezvous = new File(ctx.getFilesDir(), "peer-qa-code");
        Activity screen = null;
        try {
            if (mode.equals("receiver")) {
                screen = inst.startActivitySync(new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                inst.waitForIdleSync();
                TransferService.start(ctx, "receive", null, null);
                waitFor(() -> state.active && !state.code.isEmpty(), 15);
                Files.write(rendezvous.toPath(), state.code.getBytes(StandardCharsets.UTF_8));
                waitFor(() -> state.pending != null && state.decision != null, 90);
                JSONArray pending = state.pending;
                assertEquals(1, pending.length());
                JSONObject item = pending.getJSONObject(0);
                assertEquals(PATH, item.getString("path"));
                assertEquals(SIZE, item.getLong("size"));
                assertEquals("file", item.getString("kind"));
                state.accepted = new HashSet<>(Collections.singleton("file"));
                state.decision.countDown();
                waitFor(() -> state.status.startsWith("Received 1"), 45);
                assertArrayEquals(fixture(), Files.readAllBytes(Paths.inside(result, PATH).toPath()));
            } else {
                Uri code = Uri.parse(args.getString("peerCode", ""));
                assertEquals("vpc1", code.getScheme());
                byte[] key = android.util.Base64.decode(code.getLastPathSegment(), android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
                File f = new File(tmp, NAME); Files.write(f.toPath(), fixture());
                Source source = Content.fileSource(f, PATH, "file");
                Transfer.Progress progress = new Transfer.Progress() {
                    public void begin(long bytes, int files) {}
                    public void file(String name, int done) {}
                    public void bytes(long count) {}
                };
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(code.getHost(), code.getPort()), 15000);
                    socket.setSoTimeout(45000);
                    try (Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                        assertEquals(1, Transfer.send(ctx, wire, Collections.singletonList(source), id, "Phone Cloner QA", progress));
                    }
                }
            }
        } finally {
            if (screen != null) {
                ctx.stopService(new Intent(ctx, TransferService.class));
                waitFor(() -> !state.active, 10);
                Activity launched = screen; inst.runOnMainSync(launched::finish);
            }
            rendezvous.delete(); remove(tmp); remove(result);
            new File(ctx.getFilesDir(), "receipts/" + id + ".json").delete();
        }
    }
}
