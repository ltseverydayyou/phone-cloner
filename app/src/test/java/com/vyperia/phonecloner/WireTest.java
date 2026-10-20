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
}
