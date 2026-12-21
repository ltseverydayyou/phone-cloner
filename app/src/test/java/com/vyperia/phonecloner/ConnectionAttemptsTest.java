package com.vyperia.phonecloner;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public class ConnectionAttemptsTest {
    private static final class Link implements Closeable {
        final CountDownLatch closed = new CountDownLatch(1);
        @Override public void close() { closed.countDown(); }
    }
    @Test public void failedStandardSocketIsClosedBeforeCompatibilityAttempt() throws Exception {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        List<Link> opened = new ArrayList<>();
        try {
            Link link = ConnectionAttempts.connect(new ConnectionAttempts.Dial<Link>() {
                public Link open(int attempt) {
                    if (attempt > 0) assertEquals(0, opened.get(0).closed.getCount());
                    Link item = new Link(); opened.add(item); return item;
                }
                public void connect(Link item) throws IOException { if (opened.size() == 1) throw new IOException("SDP failed"); }
            }, 3, 100, timer, () -> false);
            assertEquals(2, opened.size()); assertSame(opened.get(1), link);
            timer.schedule(() -> {}, 150, TimeUnit.MILLISECONDS).get(2, TimeUnit.SECONDS);
            assertEquals(1, link.closed.getCount());
            link.close();
        } finally { timer.shutdownNow(); }
    }
    @Test public void socketCreationFailureAlsoAllowsFallback() throws Exception {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger attempts = new AtomicInteger();
        try {
            Link link = ConnectionAttempts.connect(new ConnectionAttempts.Dial<Link>() {
                public Link open(int attempt) throws IOException {
                    attempts.incrementAndGet();
                    if (attempt == 0) throw new IOException("Legacy OEM rejected socket");
                    return new Link();
                }
                public void connect(Link item) {}
            }, 2, 100, timer, () -> false);
            assertEquals(2, attempts.get()); link.close();
        } finally { timer.shutdownNow(); }
    }
    @Test public void deadlineClosesBlockedConnectionAndCancellationStopsRetries() throws Exception {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        Link first = new Link(); AtomicBoolean stop = new AtomicBoolean();
        try {
            try {
                ConnectionAttempts.connect(new ConnectionAttempts.Dial<Link>() {
                    public Link open(int attempt) { assertEquals(0, attempt); return first; }
                    public void connect(Link item) throws IOException {
                        try { assertTrue(item.closed.await(2, TimeUnit.SECONDS)); }
                        catch (InterruptedException error) { throw new IOException(error); }
                        stop.set(true); throw new IOException("closed");
                    }
                }, 3, 80, timer, stop::get);
                fail("Cancelled connection returned");
            } catch (InterruptedIOException expected) {}
            assertEquals(0, first.closed.getCount());
        } finally { timer.shutdownNow(); }
    }
    @Test public void bluetoothIdleGuardUnblocksReadWithoutPlatformReadTimeout() throws Exception {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             Socket client = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
             Socket peer = listener.accept();
             IdleTimeout timeout = new IdleTimeout(client, client.getInputStream(), client.getOutputStream(), timer, 100)) {
            try { timeout.input.read(); fail("Idle socket did not time out"); }
            catch (SocketTimeoutException expected) { assertTrue(expected.getMessage().contains("Bluetooth")); }
        } finally { timer.shutdownNow(); }
    }
}
