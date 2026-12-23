package com.vyperia.phonecloner;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class WireTest {
    @Test public void encryptedRecordsRoundTrip() throws Exception {
        byte[] key = Wire.random(32);
        byte[] large = Wire.random(200000);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> recv = pool.submit(() -> {
                try (Socket socket = listener.accept(); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                    assertEquals("hello", wire.text());
                    assertArrayEquals(large, wire.read());
                    wire.text("verified");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort()); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                wire.text("hello");
                wire.write(large);
                assertEquals("verified", wire.text());
            }
            recv.get(10, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
    }

    @Test public void wrongPairingKeyIsRejected() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<Boolean> recv = pool.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(2000);
                    Wire.connect(socket.getInputStream(), socket.getOutputStream(), Wire.random(32), false);
                    return false;
                } catch (IOException e) { return true; }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                socket.setSoTimeout(2000);
                try {
                    Wire.connect(socket.getInputStream(), socket.getOutputStream(), Wire.random(32), true);
                    fail("Unmatched key was accepted");
                } catch (IOException expected) {}
            }
            assertTrue(recv.get(5, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @Test public void protocolRejectsOversizedAndTamperedRecords() throws Exception {
        for (boolean tamper : new boolean[]{false, true}) {
            byte[] key = Wire.random(32);
            ExecutorService pool = Executors.newSingleThreadExecutor();
            try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Future<Boolean> recv = pool.submit(() -> {
                    try (Socket socket = listener.accept()) {
                        socket.setSoTimeout(2000);
                        Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, false);
                        try { wire.read(); return false; } catch (Exception expected) { return true; }
                    }
                });
                try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort())) {
                    Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true);
                    DataOutputStream raw = new DataOutputStream(socket.getOutputStream());
                    if (tamper) { raw.writeInt(32); raw.write(Wire.random(32)); }
                    else raw.writeInt(Integer.MAX_VALUE);
                    raw.flush();
                    assertTrue(recv.get(5, TimeUnit.SECONDS));
                }
            } finally { pool.shutdownNow(); }
        }
    }

    @Test public void traversalAndUnsafeNamesAreRejected() throws Exception {
        for (String value : new String[]{"../x", "/x", "a/../../b", "a//b", "a\\b", "a\u0000b", "a/./b", "C:/file"}) {
            try { Paths.clean(value); fail("Accepted: " + value); } catch (IOException expected) {}
        }
        assertEquals("DCIM/Camera/a.jpg", Paths.clean("DCIM/Camera/a.jpg"));
    }
    @Test public void actualLegacyPeerReadsBufferedFramesAndNewPeerReadsLegacy() throws Exception {
        byte[] key = Wire.random(32), data = Wire.random(Wire.MAX);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> peer = pool.submit(() -> {
                try (Socket socket = listener.accept(); LegacyWire wire = LegacyWire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                    assertEquals("hello", wire.text());
                    assertArrayEquals(data, wire.read());
                    byte[] partial = wire.read();
                    assertArrayEquals(Arrays.copyOfRange(data, 7, 1000), partial);
                    wire.write(data);
                    wire.text("ok");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort()); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                socket.setSoTimeout(5000);
                wire.textBuffered("hello"); wire.writeBuffered(data, 0, data.length);
                wire.writeBuffered(data, 7, 993); wire.flush();
                byte[] destination = new byte[Wire.MAX + 16];
                assertEquals(data.length, wire.readInto(destination));
                assertArrayEquals(data, Arrays.copyOf(destination, data.length));
                assertEquals("ok", wire.text());
            }
            peer.get(10, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
    }

    @Test public void manyBufferedRecordsRoundTripInSequence() throws Exception {
        byte[] key = Wire.random(32), data = Wire.random(Wire.MAX);
        final int count = 128; // 32 MiB at full-size Wi-Fi records.
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> recv = pool.submit(() -> {
                try (Socket socket = listener.accept(); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, false)) {
                    byte[] destination = new byte[Wire.MAX + 16];
                    for (int i = 0; i < count; i++) {
                        assertEquals(data.length, wire.readInto(destination));
                        for (int j = 0; j < data.length; j += 8191) assertEquals(data[j], destination[j]);
                    }
                    wire.text("verified");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            long start = System.nanoTime();
            try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort()); Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), key, true)) {
                socket.setSoTimeout(10000);
                for (int i = 0; i < count; i++) wire.writeBuffered(data, 0, data.length);
                wire.flush(); assertEquals("verified", wire.text());
            }
            recv.get(15, TimeUnit.SECONDS);
            double seconds = (System.nanoTime() - start) / 1e9;
            System.out.printf(Locale.US, "Wire loopback 32 MiB = %.1f MiB/s (not physical link speed)%n", 32.0 / seconds);
        } finally { pool.shutdownNow(); }
    }
}
