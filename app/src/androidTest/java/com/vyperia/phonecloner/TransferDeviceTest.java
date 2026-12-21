package com.vyperia.phonecloner;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.*;
import org.junit.runner.RunWith;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TransferDeviceTest {
    private final Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Transfer.Progress progress = new Transfer.Progress() {
        public void begin(long bytes, int files) {}
        public void file(String name, int done) {}
        public void bytes(long count) {}
    };

    private int run(List<Source> rows, String id, Set<String> accepted, boolean expectReject) throws Exception {
        byte[] key = Wire.random(32);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            Future<Integer> recv = pool.submit(() -> {
                try (Socket socket = listener.accept(); Wire wire = Wire.connect(socket.getInputStream(),socket.getOutputStream(),key,false)) {
                    socket.setSoTimeout(15000);
                    return Transfer.receive(ctx,wire,(name,manifest) -> new HashSet<>(accepted),progress);
                }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(),listener.getLocalPort()); Wire wire = Wire.connect(socket.getInputStream(),socket.getOutputStream(),key,true)) {
                socket.setSoTimeout(15000);
                try {
                    int sent = Transfer.send(ctx,wire,rows,id,"Device test",progress);
                    assertFalse(expectReject); assertEquals(sent,(int)recv.get(15,TimeUnit.SECONDS)); return sent;
                } catch (Exception e) { if (!expectReject) throw e; return -1; }
            }
        } finally { pool.shutdownNow(); }
    }
    private Source fixture(File dir, String name, byte[] bytes, String kind) throws Exception {
        File file = new File(dir,name); Files.write(file.toPath(),bytes);
        return Content.fileSource(file,"Files/"+name,kind);
    }
    private void delete(File file) {
        if (file.isDirectory()) { File[] rows=file.listFiles(); if(rows!=null)for(File row:rows)delete(row); }
        file.delete();
    }
    private void until(Callable<Boolean> condition) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 10000;
        while (!condition.call()) {
            if (android.os.SystemClock.elapsedRealtime() > deadline) fail("Timed out waiting for receiver lifecycle");
            Thread.sleep(25);
        }
    }
    @Test public void foregroundReceiverAndSystemBarInsets() throws Exception {
        android.app.Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        android.app.Activity activity = inst.startActivitySync(new android.content.Intent(ctx, MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        AppState state = AppState.get(ctx);
        String id = UUID.randomUUID().toString();
        File fixtures = new File(ctx.getCacheDir(), "fixture-" + id);
        assertTrue(fixtures.mkdirs());
        File received = new File(TransferStore.root(ctx), id);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            inst.waitForIdleSync();
            TransferService.start(ctx, "receive", null, null);
            until(() -> state.active && !state.code.isEmpty());
            android.net.Uri code = android.net.Uri.parse(state.code);
            byte[] key = android.util.Base64.decode(code.getLastPathSegment(), android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
            Source file = fixture(fixtures, "service-test.bin", Wire.random(310000), "file");
            Future<Integer> sender = pool.submit(() -> {
                try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), code.getPort()); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                    socket.setSoTimeout(15000);
                    return Transfer.send(ctx, wire, Arrays.asList(file), id, "Own-device test", progress);
                }
            });
            until(() -> state.pending != null && state.decision != null);
            state.accepted = new HashSet<>(Arrays.asList("file"));
            state.decision.countDown();
            assertEquals(1, (int)sender.get(15, TimeUnit.SECONDS));
            until(() -> state.status.startsWith("Received 1"));
            assertArrayEquals(Files.readAllBytes(new File(file.from).toPath()), Files.readAllBytes(Paths.inside(received, file.path).toPath()));
            if (android.os.Build.VERSION.SDK_INT >= 30) inst.runOnMainSync(() -> {
                android.view.ViewGroup content = activity.findViewById(android.R.id.content);
                android.widget.FrameLayout frame = (android.widget.FrameLayout)content.getChildAt(0);
                android.view.WindowInsets insets = frame.getRootWindowInsets();
                assertNotNull(insets);
                int top = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout()).top;
                assertEquals(top, frame.getPaddingTop());
                assertTrue(frame.getChildAt(0).getTop() >= top);
            });
        } finally {
            ctx.stopService(new android.content.Intent(ctx, TransferService.class));
            until(() -> !state.active);
            inst.runOnMainSync(activity::finish);
            pool.shutdownNow(); delete(fixtures); delete(received);
            new File(ctx.getFilesDir(), "receipts/" + id + ".json").delete();
        }
    }
    @Test public void fileTransferSubsetAndRetry() throws Exception {
        String id=UUID.randomUUID().toString(); File fixtures=new File(ctx.getCacheDir(),"fixture-"+id); assertTrue(fixtures.mkdirs());
        File received=new File(TransferStore.root(ctx),id);
        try {
            Source a=fixture(fixtures,"large.bin",Wire.random(1048699),"file");
            Source b=fixture(fixtures,"empty.txt",new byte[0],"file");
            Source c=fixture(fixtures,"contact.vcf","VCARD".getBytes(),"contacts");
            List<Source> rows=Arrays.asList(a,b,c); Set<String> allowed=new HashSet<>(Arrays.asList("file"));
            assertEquals(2,run(rows,id,allowed,false));
            File saved=Paths.inside(received,a.path);
            assertArrayEquals(Files.readAllBytes(new File(a.from).toPath()),Files.readAllBytes(saved.toPath()));
            assertTrue(Paths.inside(received,b.path).isFile());
            assertFalse(Paths.inside(received,c.path).exists());
            long stamp=saved.lastModified();
            assertEquals(2,run(rows,id,allowed,false));
            assertEquals(stamp,saved.lastModified());
        } finally { delete(fixtures);delete(received);new File(ctx.getFilesDir(),"receipts/"+id+".json").delete(); }
    }
    @Test public void corruptedReceivedFileIsRepairedAndKept() throws Exception {
        String id=UUID.randomUUID().toString(); File fixtures=new File(ctx.getCacheDir(),"fixture-"+id); assertTrue(fixtures.mkdirs());
        File received=new File(TransferStore.root(ctx),id);
        try {
            Source a=fixture(fixtures,"test.bin",Wire.random(100000),"file");
            List<Source> rows=Arrays.asList(a); Set<String> allowed=new HashSet<>(Arrays.asList("file"));
            assertEquals(1,run(rows,id,allowed,false));
            File saved=Paths.inside(received,a.path); Files.write(saved.toPath(),new byte[]{1,2,3});
            assertEquals(1,run(rows,id,allowed,false));
            assertArrayEquals(Files.readAllBytes(new File(a.from).toPath()),Files.readAllBytes(saved.toPath()));
            assertEquals(2,saved.getParentFile().listFiles().length);
        } finally { delete(fixtures);delete(received);new File(ctx.getFilesDir(),"receipts/"+id+".json").delete(); }
    }
    @Test public void declinedTransferWritesNothing() throws Exception {
        String id=UUID.randomUUID().toString(); File fixtures=new File(ctx.getCacheDir(),"fixture-"+id); assertTrue(fixtures.mkdirs());
        try {
            Source a=fixture(fixtures,"test.bin",Wire.random(8000),"file");
            assertEquals(-1,run(Arrays.asList(a),id,new HashSet<>(),true));
            assertFalse(new File(TransferStore.root(ctx),id).exists());
        } finally { delete(fixtures); }
    }
}
