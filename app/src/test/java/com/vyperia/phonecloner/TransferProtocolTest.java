package com.vyperia.phonecloner;

import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class TransferProtocolTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File root, receipts;
    private final Set<String> accepted = Collections.singleton("file");
    private final Transfer.Progress progress = new Transfer.Progress() {
        public void begin(long bytes, int count) {}
        public void file(String name, int completed) {}
        public void bytes(long count) {}
    };
    @Before public void setup() throws Exception { root = temp.newFolder("received"); receipts = temp.newFolder("receipts"); }
    private Source source(String name, byte[] data) throws Exception {
        File file = temp.newFile(name); Files.write(file.toPath(), data);
        return new Source(file.getPath(), "Files/" + name, "file", "file", data.length, 0);
    }
    private JSONArray manifest(List<Source> rows) throws Exception {
        JSONArray out = new JSONArray(); for (Source row : rows) out.put(row.json(false)); return out;
    }
    private TransferStore store(String id, List<Source> rows) throws Exception { return new TransferStore(root, receipts, id, manifest(rows)); }
    interface Sender { int send(Wire wire) throws Exception; }
    private static final class Result {
        int sent, received = -1; Throwable error;
    }
    private Result exchange(String id, Sender sender) throws Exception {
        byte[] key = Wire.random(32);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<Integer> receiver = pool.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(5000);
                    try (Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                        return Transfer.receive(wire, (name, rows) -> accepted, progress,
                            (batch, rows) -> new TransferStore(root, receipts, batch, rows));
                    }
                }
            });
            Result result = new Result();
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                socket.setSoTimeout(5000);
                try (Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) { result.sent = sender.send(wire); }
            }
            try { result.received = receiver.get(10, TimeUnit.SECONDS); }
            catch (ExecutionException error) { result.error = error.getCause(); }
            return result;
        } finally { pool.shutdownNow(); }
    }
    private JSONObject read(Wire wire, String type) throws Exception {
        JSONObject result = new JSONObject(wire.text()); assertEquals(type, result.getString("type")); return result;
    }
    private JSONObject prepare(Wire wire, String id, List<Source> rows, boolean resume) throws Exception {
        JSONObject hello = new JSONObject().put("type", "manifest").put("id", id).put("name", "Test phone").put("count", rows.size());
        if (resume) hello.put("resume", 1);
        wire.text(hello.toString());
        wire.text(new JSONObject().put("type", "entries").put("files", manifest(rows)).toString());
        read(wire, "accept");
        wire.text(new JSONObject().put("type", "file").put("index", 0).toString());
        return read(wire, "ready");
    }
    private void finish(Wire wire, byte[] data) throws Exception {
        wire.text(new JSONObject().put("type", "checksum").put("sha256", Paths.hex(MessageDigest.getInstance("SHA-256").digest(data))).toString());
        read(wire, "verified");
        wire.text(new JSONObject().put("type", "done").toString());
        read(wire, "done");
    }
    @Test public void interruptedFileResumesAndMatchesOriginal() throws Exception {
        byte[] bytes = Wire.random(750123);
        Source source = source("resume.bin", bytes);
        List<Source> rows = Collections.singletonList(source);
        String id = UUID.randomUUID().toString();
        Result interrupted = exchange(id, wire -> {
            JSONObject ready = prepare(wire, id, rows, true);
            assertEquals(0, ready.getLong("offset"));
            wire.text(new JSONObject().put("type", "resume").put("offset", 0).toString());
            wire.write(Arrays.copyOf(bytes, 131072));
            return 0;
        });
        assertTrue(interrupted.error instanceof IOException);
        TransferStore store = store(id, rows);
        assertEquals(131072, store.partial(source.path).length());
        assertFalse(store.target(source.path).exists());
        long[] reused = {0};
        Transfer.Progress tracking = new Transfer.Progress() {
            public void begin(long total, int files) {}
            public void file(String name, int complete) {}
            public void bytes(long count) {}
            public void reused(long count) { reused[0] += count; }
        };
        Result retry = exchange(id, wire -> Transfer.send(null, wire, rows, id, "Sender", tracking, 16384));
        assertNull(retry.error); assertEquals(1, retry.received); assertEquals(131072, reused[0]);
        assertArrayEquals(bytes, Files.readAllBytes(store.target(source.path).toPath()));
        assertFalse(store.partial(source.path).exists());
    }
    @Test public void wrongPartialPrefixRestartsWithoutKeepingCorruption() throws Exception {
        byte[] bytes = Wire.random(300123);
        Source source = source("prefix.bin", bytes);
        List<Source> rows = Collections.singletonList(source); String id = UUID.randomUUID().toString();
        TransferStore store = store(id, rows);
        Files.write(store.partial(source.path).toPath(), new byte[100000]);
        long[] reused = {0};
        Transfer.Progress tracking = new Transfer.Progress() {
            public void begin(long n, int count) {}
            public void file(String name, int complete) {}
            public void bytes(long n) {}
            public void reused(long n) { reused[0] += n; }
        };
        Result result = exchange(id, wire -> Transfer.send(null, wire, rows, id, "Sender", tracking));
        assertNull(result.error); assertEquals(0, reused[0]);
        assertArrayEquals(bytes, Files.readAllBytes(store.target(source.path).toPath()));
    }
    @Test public void finishedFilesAreVerifiedBeforeSkippingAndChangedCopyIsKept() throws Exception {
        byte[] bytes = Wire.random(16000);
        Source source = source("finished.bin", bytes);
        List<Source> rows = Collections.singletonList(source); String id = UUID.randomUUID().toString();
        assertNull(exchange(id, wire -> Transfer.send(null, wire, rows, id, "Sender", progress)).error);
        TransferStore store = store(id, rows);
        File saved = store.target(source.path); long stamp = saved.lastModified();
        assertNull(exchange(id, wire -> Transfer.send(null, wire, rows, id, "Sender", progress)).error);
        assertEquals(stamp, saved.lastModified());
        Files.write(saved.toPath(), new byte[]{1,2,3});
        assertNull(exchange(id, wire -> Transfer.send(null, wire, rows, id, "Sender", progress)).error);
        assertArrayEquals(bytes, Files.readAllBytes(saved.toPath()));
        File[] previous = saved.getParentFile().listFiles((dir, name) -> name.contains(".previous-"));
        assertNotNull(previous); assertEquals(1, previous.length);
        assertArrayEquals(new byte[]{1,2,3}, Files.readAllBytes(previous[0].toPath()));
    }
    @Test public void newReceiverStillAcceptsLegacySenderAndEmptyFiles() throws Exception {
        byte[] bytes = Wire.random(18000);
        Source source = source("legacy.bin", bytes); List<Source> rows = Collections.singletonList(source);
        String id = UUID.randomUUID().toString();
        Result result = exchange(id, wire -> {
            JSONObject ready = prepare(wire, id, rows, false);
            assertFalse(ready.has("resume")); wire.write(bytes); finish(wire, bytes); return 1;
        });
        assertNull(result.error); assertEquals(1, result.received);
        Source empty = source("empty.bin", new byte[0]); String emptyId = UUID.randomUUID().toString();
        assertNull(exchange(emptyId, wire -> Transfer.send(null, wire, Collections.singletonList(empty), emptyId, "Sender", progress)).error);
        assertEquals(0, store(emptyId, Collections.singletonList(empty)).target(empty.path).length());
    }
    @Test public void newSenderStillWorksWithLegacyReceiver() throws Exception {
        byte[] bytes = Wire.random(26000); Source source = source("old-receiver.bin", bytes);
        byte[] key = Wire.random(32); ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<byte[]> receiver = pool.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(5000);
                    try (Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                        read(wire, "manifest"); read(wire, "entries");
                        wire.text(new JSONObject().put("type", "accept").put("kinds", new JSONArray().put("file")).toString());
                        read(wire, "file");
                        wire.text(new JSONObject().put("type", "ready").put("skip", false).toString());
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        while (out.size() < bytes.length) out.write(wire.read());
                        read(wire, "checksum");
                        wire.text(new JSONObject().put("type", "verified").toString());
                        read(wire, "done"); wire.text(new JSONObject().put("type", "done").toString());
                        return out.toByteArray();
                    }
                }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                socket.setSoTimeout(5000);
                try (Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                    assertEquals(1, Transfer.send(null, wire, Collections.singletonList(source), UUID.randomUUID().toString(), "Sender", progress));
                }
            }
            assertArrayEquals(bytes, receiver.get(10, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }
    @Test public void failedChecksumDiscardsPartialAndCleanupKeepsFinishedFiles() throws Exception {
        byte[] bytes = Wire.random(9000); Source source = source("bad-checksum.bin", bytes);
        List<Source> rows = Collections.singletonList(source); String id = UUID.randomUUID().toString();
        Result result = exchange(id, wire -> {
            prepare(wire, id, rows, true);
            wire.text(new JSONObject().put("type", "resume").put("offset", 0).toString()); wire.write(bytes);
            wire.text(new JSONObject().put("type", "checksum").put("sha256", String.join("", Collections.nCopies(64, "0"))).toString());
            return 0;
        });
        assertTrue(result.error instanceof IOException);
        TransferStore store = store(id, rows); assertFalse(store.partial(source.path).exists());
        Files.write(store.partial(source.path).toPath(), new byte[]{1,2});
        File complete = new File(root, id + "/finished.txt"); Files.write(complete.toPath(), bytes);
        assertEquals(1, TransferStore.clearPartials(Collections.singleton(root)));
        assertArrayEquals(bytes, Files.readAllBytes(complete.toPath())); assertFalse(store.partial(source.path).exists());
    }
    @Test public void partialsAreBoundToManifestAndReservedNamesAreRejected() throws Exception {
        Source a = source("identity-a.bin", new byte[]{1}); Source b = source("identity-b.bin", new byte[]{2});
        String id = UUID.randomUUID().toString(); store(id, Collections.singletonList(a));
        try { store(id, Collections.singletonList(b)); fail("Changed manifest reused the same partial store"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("different selection")); }
        assertTrue(TransferStore.reserved(".VPC-PARTIALS/anything"));
        try { store(id, Collections.singletonList(a)).target(".vpc-partials/file"); fail("Internal partial path accepted"); }
        catch (IOException expected) {}
    }
    @Test public void negotiatedFreshFileSkipsEmptyResumeRoundTrip() throws Exception {
        byte[] data = Wire.random(65539);
        Source source = source("fresh-fast.bin", data);
        List<Source> rows = Collections.singletonList(source);
        String id = UUID.randomUUID().toString();
        Result result = exchange(id, wire -> {
            wire.text(new JSONObject().put("type", "manifest").put("id", id).put("name", "Test phone")
                .put("count", 1).put("resume", 1).put("fastResume", 1).toString());
            wire.text(new JSONObject().put("type", "entries").put("files", manifest(rows)).toString());
            read(wire, "accept");
            wire.text(new JSONObject().put("type", "file").put("index", 0).toString());
            JSONObject ready = read(wire, "ready");
            assertTrue(ready.getBoolean("fastResume"));
            assertEquals(0, ready.getLong("offset"));
            wire.writeBuffered(data, 0, data.length);
            finish(wire, data);
            return 1;
        });
        assertNull(result.error); assertEquals(1, result.received);
        assertArrayEquals(data, Files.readAllBytes(store(id, rows).target(source.path).toPath()));
    }

    @Test public void receiptJournalSurvivesProcessDeathAndCompactsIntoLegacyFormat() throws Exception {
        byte[] data = Wire.random(7000), second = Wire.random(42);
        Source a = source("journal-a.bin", data), b = source("journal-b.bin", second);
        List<Source> rows = Arrays.asList(a, b); String id = UUID.randomUUID().toString();
        String aHash = Paths.hex(MessageDigest.getInstance("SHA-256").digest(data));
        String bHash = Paths.hex(MessageDigest.getInstance("SHA-256").digest(second));
        TransferStore prior = store(id, rows);
        Files.write(prior.partial(a.path).toPath(), data);
        prior.commit(0, a.path, prior.partial(a.path), aHash, 0);
        // No close/checkpoint: simulate abrupt process death after the acknowledged file.
        File receipt = new File(receipts, id + ".json"), journal = new File(receipt.getPath() + ".journal");
        assertTrue(journal.isFile());
        assertFalse(new JSONObject(new String(Files.readAllBytes(receipt.toPath()), java.nio.charset.StandardCharsets.UTF_8)).has("0"));
        try (FileOutputStream out = new FileOutputStream(journal, true)) {
            out.write("torn-record".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        }
        try (TransferStore recovered = store(id, rows)) {
            assertTrue(recovered.completed(0, a.json(false)));
            Files.write(recovered.partial(b.path).toPath(), second);
            recovered.commit(1, b.path, recovered.partial(b.path), bHash, 0);
        }
        JSONObject compact = new JSONObject(new String(Files.readAllBytes(receipt.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(aHash, compact.getString("0"));
        assertEquals(bHash, compact.getString("1"));
        assertFalse(journal.exists());
    }
    @Test public void oversizedUtf8ManifestIsSplitWithoutChangingV1PageFormat() throws Exception {
        List<Source> rows = new ArrayList<>();
        String part = String.join("", Collections.nCopies(230, "\u4e2d"));
        for (int i = 0; i < 110; i++) rows.add(new Source("unused",
            part + "/" + part + "/" + part + "/" + part + "/" + i + ".bin", "file", "file", 0, 0));
        byte[] key = Wire.random(32);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<Integer> recv = pool.submit(() -> {
                try (Socket socket = listener.accept(); LegacyWire wire = LegacyWire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                    JSONObject hello = new JSONObject(wire.text()); int total = hello.getInt("count"), seen = 0, pages = 0;
                    while (seen < total) {
                        JSONArray page = new JSONObject(wire.text()).getJSONArray("files");
                        assertTrue(page.length() > 0 && page.length() <= 100);
                        for (int i = 0; i < page.length(); i++) assertEquals(rows.get(seen++).path, page.getJSONObject(i).getString("path"));
                        pages++;
                    }
                    // Select no matching file kinds; only exercising the manifest.
                    wire.text(new JSONObject().put("type", "accept").put("kinds", new JSONArray().put("contacts")).toString());
                    assertEquals("done", new JSONObject(wire.text()).getString("type"));
                    wire.text(new JSONObject().put("type", "done").toString());
                    return pages;
                }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort()); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                socket.setSoTimeout(5000);
                assertEquals(0, Transfer.send(null, wire, rows, UUID.randomUUID().toString(), "Test", progress));
            }
            assertTrue(recv.get(10, TimeUnit.SECONDS) > 1);
        } finally { pool.shutdownNow(); }
    }
}
