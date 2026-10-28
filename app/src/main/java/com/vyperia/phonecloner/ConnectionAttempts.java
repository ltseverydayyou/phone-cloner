package com.vyperia.phonecloner;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Bounded connection attempts; every unsuccessful socket is closed before retrying. */
public final class ConnectionAttempts {
    public interface Dial<T extends Closeable> {
        T open(int attempt) throws IOException;
        void connect(T socket) throws IOException;
        default void discard(T socket) {}
    }
    private ConnectionAttempts() {}
    private static void close(Closeable socket) {
        try { socket.close(); } catch (IOException ignored) {}
    }
    public static <T extends Closeable> T connect(Dial<T> dial, int count, long timeoutMillis,
            ScheduledExecutorService timer, BooleanSupplier stopped) throws IOException {
        if (count < 1 || timeoutMillis < 1) throw new IllegalArgumentException("Invalid connection deadline");
        IOException last = null;
        for (int attempt = 0; attempt < count; attempt++) {
            if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Transfer cancelled");
            T socket;
            try { socket = dial.open(attempt); }
            catch (IOException error) { last = error; continue; }
            AtomicBoolean settled = new AtomicBoolean();
            ScheduledFuture<?> deadline = null;
            boolean connected = false;
            try {
                deadline = timer.schedule(() -> { if (settled.compareAndSet(false, true)) close(socket); }, timeoutMillis, TimeUnit.MILLISECONDS);
                dial.connect(socket);
                if (stopped.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Transfer cancelled");
                if (!settled.compareAndSet(false, true)) throw new SocketTimeoutException("Bluetooth connection timed out");
                connected = true;
                return socket;
            } catch (IOException error) {
                last = error;
            } finally {
                settled.set(true);
                if (deadline != null) deadline.cancel(false);
                if (!connected) { close(socket); dial.discard(socket); }
            }
        }
        throw new IOException("Bluetooth couldn't connect. Restart Receive on the other phone, try Compatibility mode, or use a Wi-Fi hotspot.", last);
    }
}
