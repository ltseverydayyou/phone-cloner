package com.vyperia.phonecloner;

import java.io.*;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Closes a stalled Bluetooth socket, whose platform API has no read timeout. */
public final class IdleTimeout implements Closeable {
    private final Closeable connection;
    private volatile ScheduledFuture<?> check;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile long lastActivity = System.nanoTime(), limit;
    private volatile boolean expired;
    public final InputStream input;
    public final OutputStream output;

    public IdleTimeout(Closeable connection, InputStream input, OutputStream output,
            ScheduledExecutorService timer, long timeoutMillis) {
        this.connection = connection;
        timeout(timeoutMillis);
        this.input = new FilterInputStream(input) {
            @Override public int read() throws IOException {
                try { int value = in.read(); if (value >= 0) touch(); return value; }
                catch (IOException error) { throw explain(error); }
            }
            @Override public int read(byte[] bytes, int offset, int count) throws IOException {
                try { int n = in.read(bytes, offset, count); if (n > 0) touch(); return n; }
                catch (IOException error) { throw explain(error); }
            }
        };
        this.output = new FilterOutputStream(output) {
            @Override public void write(int value) throws IOException {
                try { out.write(value); touch(); } catch (IOException error) { throw explain(error); }
            }
            @Override public void write(byte[] bytes, int offset, int count) throws IOException {
                try { out.write(bytes, offset, count); if (count > 0) touch(); }
                catch (IOException error) { throw explain(error); }
            }
            @Override public void flush() throws IOException {
                try { out.flush(); } catch (IOException error) { throw explain(error); }
            }
        };
        long interval = Math.max(10, Math.min(1000, timeoutMillis / 4));
        check = timer.scheduleAtFixedRate(() -> {
            if (!closed.get() && System.nanoTime() - lastActivity >= limit) {
                expired = true;
                try { close(); } catch (IOException ignored) {}
            }
        }, interval, interval, TimeUnit.MILLISECONDS);
    }
    public void timeout(long millis) {
        if (millis < 1) throw new IllegalArgumentException("Invalid idle timeout");
        limit = TimeUnit.MILLISECONDS.toNanos(millis);
        touch();
    }
    private void touch() { lastActivity = System.nanoTime(); }
    private IOException explain(IOException error) {
        if (!expired) return error;
        SocketTimeoutException timeout = new SocketTimeoutException("Bluetooth connection timed out");
        timeout.initCause(error);
        return timeout;
    }
    @Override public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            ScheduledFuture<?> pending = check;
            if (pending != null) pending.cancel(false);
            connection.close();
        }
    }
}
