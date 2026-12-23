package com.vyperia.phonecloner;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TransferService extends Service {
    public static final UUID BT_ID = UUID.fromString("4e35fb92-a52a-4efe-b201-df7dcbd626fe");
    public static final UUID BT_COMPAT_ID = UUID.fromString("4e35fb92-a52a-4efe-b201-df7dcbd626ff");
    private static final int NOTICE = 42;
    private final ExecutorService io = Executors.newCachedThreadPool();
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();
    private final List<Closeable> sockets = new CopyOnWriteArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean transferring = new AtomicBoolean();
    private final AtomicBoolean btOpen = new AtomicBoolean(), btCompatOpen = new AtomicBoolean();
    private AppState state;
    private PowerManager.WakeLock wake;
    private byte[] secret;
    private volatile boolean stopped;
    private int failures;
    private long noticeAt;

    public static void start(Context ctx, String action, String code, String device) {
        Intent intent = new Intent(ctx, TransferService.class).setAction(action);
        if (code != null) intent.putExtra("code", code);
        if (device != null) intent.putExtra("device", device);
        ctx.startForegroundService(intent);
    }
    public static void bluetooth(Context ctx) {
        ctx.startService(new Intent(ctx, TransferService.class).setAction("bluetooth"));
    }
    @Override public void onCreate() {
        super.onCreate();
        state = AppState.get(this);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("transfers", Words.text(this, "Phone transfers"), NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if ("bluetooth".equals(intent.getAction())) {
            if (state.active && state.receiving) io.submit(this::receiveBluetooth);
            else stopSelf();
            return START_NOT_STICKY;
        }
        if ("stop".equals(intent.getAction())) { state.status = "Stopped"; stopSelf(); return START_NOT_STICKY; }
        if (state.active || state.busy) { if (!state.active) stopSelf(); return START_NOT_STICKY; }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE, notification("Preparing transfer"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(NOTICE, notification("Preparing transfer"));
            state.active = true; state.error = ""; state.done = 0; state.total = 0; state.finished = 0; state.reused = 0; state.started = 0;
            PowerManager pm = getSystemService(PowerManager.class);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhoneCloner:transfer");
            wake.acquire(2 * 60 * 60 * 1000L);
            if ("receive".equals(intent.getAction())) io.submit(this::receive);
            else io.submit(() -> send(intent.getStringExtra("code"), intent.getStringExtra("device")));
        } catch (Exception e) { state.fail(e); stopSelf(); }
        return START_NOT_STICKY;
    }
    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TransferService.class).setAction("stop"), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, "transfers").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Vyperia Phone Cloner").setContentText(Words.message(this, text)).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(null, Words.text(this, "Stop"), stop).build());
        if (state.total > 0) builder.setProgress(1000, (int)Math.min(1000, state.done * 1000d / state.total), false);
        return builder.build();
    }
    private void notice(String text) {
        long now = SystemClock.elapsedRealtime();
        if (now - noticeAt < 900) return;
        noticeAt = now;
        try { getSystemService(NotificationManager.class).notify(NOTICE, notification(text)); } catch (SecurityException ignored) {}
    }
    private Transfer.Progress progress(boolean receiving, IdleTimeout timeout) {
        return new Transfer.Progress() {
            @Override public void begin(long bytes, int files) {
                state.total = bytes; state.files = files; state.done = 0; state.finished = 0;
                state.reused = 0; state.started = SystemClock.elapsedRealtime();
                if (timeout != null) timeout.timeout(5 * 60 * 1000L);
                state.status = receiving ? "Receiving files" : "Sending files";
            }
            @Override public void file(String name, int completed) {
                state.detail = name; state.finished = completed;
                if (SystemClock.elapsedRealtime() - noticeAt >= 900) notice(Words.message(TransferService.this, state.status) + " · " + completed + "/" + state.files);
            }
            @Override public void reused(long count) { state.reused += count; }
            @Override public void bytes(long count) { state.done = count; if (SystemClock.elapsedRealtime() - noticeAt >= 900) notice(Words.message(TransferService.this, state.status) + " · " + Paths.bytes(count)); }
        };
    }
    public static List<String> addresses() throws SocketException {
        ArrayList<String> ips = new ArrayList<>();
        Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
        if (nets == null) return ips;
        while (nets.hasMoreElements()) {
            NetworkInterface net = nets.nextElement();
            if (!net.isUp() || net.isLoopback() || net.getName().startsWith("tun") || net.getName().startsWith("rmnet")) continue;
            Enumeration<InetAddress> all = net.getInetAddresses();
            while (all.hasMoreElements()) {
                InetAddress address = all.nextElement();
                if (address instanceof Inet4Address && !address.isLoopbackAddress() && address.isSiteLocalAddress()) ips.add(address.getHostAddress());
            }
        }
        return ips;
    }
    private void receive() {
        state.receiving = true;
        try {
            secret = Wire.random(32);
            ServerSocket listener = new ServerSocket();
            listener.setReuseAddress(true); listener.bind(new InetSocketAddress(0)); sockets.add(listener);
            List<String> ips = addresses();
            String host = ips.isEmpty() ? "127.0.0.1" : ips.get(0);
            state.code = "vpc1://" + host + ":" + listener.getLocalPort() + "/" + Base64.encodeToString(secret, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            state.status = "Ready to receive";
            state.detail = ips.isEmpty() ? "Use Bluetooth, or connect to Wi-Fi and restart Receive" : "Scan the QR on your other phone, or copy the pairing code";
            io.submit(this::receiveBluetooth);
            main.postDelayed(this::expire, 30 * 60 * 1000L);
            while (!stopped) {
                Socket socket = listener.accept(); sockets.add(socket);
                socket.setTcpNoDelay(true); socket.setSoTimeout(15000);
                io.submit(() -> {
                    try {
                        if (!transferring.compareAndSet(false, true)) return;
                        try {
                            Wire wire = Wire.connect(socket.getInputStream(), socket.getOutputStream(), secret, false);
                            socket.setSoTimeout(360000);
                            receiveFrom(wire, "Wi-Fi", null);
                        } finally { transferring.set(false); }
                    } catch (Exception e) { receiveError(e); }
                    finally { sockets.remove(socket); try { socket.close(); } catch (IOException ignored) {} }
                });
            }
        } catch (Exception e) { if (!stopped) { state.fail(e); state.status = "Receiver stopped"; main.post(this::stopSelf); } }
    }
    private void expire() {
        if (transferring.get()) { main.postDelayed(this::expire, 10 * 60 * 1000L); return; }
        state.status = "Receiver code expired"; stopSelf();
    }
    private void receiveBluetooth() {
        io.submit(() -> listenBluetooth(false, btOpen));
        io.submit(() -> listenBluetooth(true, btCompatOpen));
    }
    private void listenBluetooth(boolean compatibility, AtomicBoolean open) {
        if (!open.compareAndSet(false, true)) return;
        BluetoothServerSocket listener = null;
        try {
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) return;
            listener = compatibility
                ? adapter.listenUsingInsecureRfcommWithServiceRecord("Vyperia Phone Cloner Compatibility", BT_COMPAT_ID)
                : adapter.listenUsingRfcommWithServiceRecord("Vyperia Phone Cloner", BT_ID);
            sockets.add(listener);
            while (!stopped) {
                BluetoothSocket socket = listener.accept(); sockets.add(socket);
                if (!transferring.compareAndSet(false, true)) { socket.close(); sockets.remove(socket); continue; }
                try (IdleTimeout timeout = new IdleTimeout(socket, socket.getInputStream(), socket.getOutputStream(), deadlines, 45000)) {
                    Wire wire = Wire.connect(timeout.input, timeout.output, secret, false);
                    timeout.timeout(6 * 60 * 1000L);
                    receiveFrom(wire, "Bluetooth", timeout);
                } catch (Exception error) { receiveError(error); }
                finally {
                    transferring.set(false); sockets.remove(socket);
                    try { socket.close(); } catch (IOException ignored) {}
                }
            }
        } catch (SecurityException error) { state.note("Bluetooth needs Nearby devices permission; Wi-Fi receiving is ready"); }
        catch (Exception error) { if (!stopped) state.note("A Bluetooth listener couldn't start. Restart Receive or use Wi-Fi."); }
        finally {
            if (listener != null) {
                sockets.remove(listener);
                try { listener.close(); } catch (IOException ignored) {}
            }
            open.set(false);
        }
    }
    private void receiveFrom(Wire wire, String transport, IdleTimeout timeout) throws Exception {
        state.transport = transport;
        try (Wire session = wire) {
            try {
                int count = Transfer.receive(this, session, (sender, rows) -> {
                    state.accepted = null;
                    CountDownLatch decision = new CountDownLatch(1);
                    state.decision = decision; state.sender = sender; state.pending = rows;
                    state.status = "Review incoming files"; state.detail = "Accept or decline on this phone.";
                    noticeAt = 0; notice("Incoming files · tap to review");
                    try {
                        if (!decision.await(5, TimeUnit.MINUTES)) throw new IOException("Receive request expired");
                        return state.accepted == null ? null : new HashSet<>(state.accepted);
                    } finally { state.pending = null; state.decision = null; }
                }, progress(true, timeout));
                state.status = "Received " + count + " files";
                state.detail = "Open Received to find your files.";
                state.note("Received " + count + " verified files over " + transport);
            } catch (Exception e) {
                try { session.text(new JSONObject().put("error", e.getMessage()).toString()); } catch (Exception ignored) {}
                throw e;
            }
        }
    }
    private synchronized void receiveError(Exception e) {
        if (stopped) return;
        state.fail(e); state.status = "Ready to receive"; state.pending = null;
        if ("Pairing code does not match".equals(e.getMessage()) && ++failures >= 8) {
            state.status = "Pairing attempts exceeded · restart Receive"; main.post(this::stopSelf);
        }
    }
    private BluetoothSocket connectBluetooth(String address) throws Exception {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) throw new IOException("Turn Bluetooth on first");
        if (Build.VERSION.SDK_INT < 31 || checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { adapter.cancelDiscovery(); } catch (SecurityException ignored) {}
        }
        BluetoothDevice target = adapter.getRemoteDevice(address);
        boolean preferCompatibility = getSharedPreferences("prefs", 0).getBoolean("bluetoothCompatibility", false);
        return ConnectionAttempts.connect(new ConnectionAttempts.Dial<BluetoothSocket>() {
            @Override public BluetoothSocket open(int attempt) throws IOException {
                boolean compatibility = preferCompatibility ? attempt == 0 : attempt == 1;
                boolean standard = preferCompatibility ? attempt == 1 : attempt == 0;
                state.detail = compatibility ? "Trying Bluetooth compatibility connection" : "Connecting with standard Bluetooth";
                // Discovery may restart between compatibility attempts.
                if (Build.VERSION.SDK_INT < 31 || checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    try { adapter.cancelDiscovery(); } catch (SecurityException ignored) {}
                }
                BluetoothSocket socket = standard ? target.createRfcommSocketToServiceRecord(BT_ID)
                    : target.createInsecureRfcommSocketToServiceRecord(compatibility ? BT_COMPAT_ID : BT_ID);
                sockets.add(socket);
                return socket;
            }
            @Override public void connect(BluetoothSocket socket) throws IOException { socket.connect(); }
            @Override public void discard(BluetoothSocket socket) { sockets.remove(socket); }
        }, 3, 20000, deadlines, () -> stopped);
    }
    private void send(String code, String device) {
        state.receiving = false;
        state.status = "Connecting to receiving phone";
        state.detail = "Keep Phone Cloner open on the new phone.";
        byte[] key = null;
        try {
            Uri uri = Uri.parse(code == null ? "" : code.trim());
            if (!"vpc1".equals(uri.getScheme()) || uri.getHost() == null || uri.getPort() < 1 || uri.getPort() > 65535) throw new IOException("Scan or paste the receiver's pairing code");
            key = Base64.decode(uri.getLastPathSegment(), Base64.URL_SAFE | Base64.NO_WRAP);
            if (key.length != 32) throw new IOException("Pairing code is incomplete");
            InputStream input; OutputStream output;
            IdleTimeout bluetoothTimeout = null;
            boolean bluetooth = device != null && !device.isEmpty();
            if (bluetooth) {
                BluetoothSocket socket = connectBluetooth(device);
                bluetoothTimeout = new IdleTimeout(socket, socket.getInputStream(), socket.getOutputStream(), deadlines, 45000);
                input = bluetoothTimeout.input; output = bluetoothTimeout.output; state.transport = "Bluetooth";
            } else {
                String host = uri.getHost();
                InetAddress address = InetAddress.getByName(host);
                if (!address.isSiteLocalAddress() && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) throw new IOException("Only local device addresses are supported");
                Socket socket = new Socket(); sockets.add(socket);
                socket.connect(new InetSocketAddress(address, uri.getPort()), 12000);
                socket.setSoTimeout(360000); socket.setTcpNoDelay(true);
                input = socket.getInputStream(); output = socket.getOutputStream(); state.transport = "Wi-Fi";
            }
            try (IdleTimeout timeout = bluetoothTimeout; Wire wire = Wire.connect(input, output, key, true)) {
                if (timeout != null) timeout.timeout(6 * 60 * 1000L);
                state.status = "Waiting for receiver approval"; state.detail = "Accept the request on your other phone";
                int count = Transfer.send(this, wire, state.sources(), state.batch(), Build.MANUFACTURER + " " + Build.MODEL, progress(false, timeout), bluetooth ? (getSharedPreferences("prefs", 0).getBoolean("bluetoothCompatibility", false) ? 16384 : 65536) : Wire.MAX);
                state.status = "Sent " + count + " files"; state.detail = "Your files are on the new phone.";
                state.note("Sent " + count + " verified files over " + state.transport);
            }
        } catch (Exception error) {
            if (!stopped) { state.fail(error); state.status = "Transfer interrupted"; state.detail = "Your finished files are safe. Send the same selection again to continue."; }
        } finally {
            if (key != null) Arrays.fill(key, (byte)0);
            main.post(this::stopSelf);
        }
    }
    @Override public void onDestroy() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        if (state != null) {
            if (state.decision != null) state.decision.countDown();
            state.active = false; state.receiving = false; state.code = ""; state.pending = null;
        }
        for (Closeable socket : sockets) try { socket.close(); } catch (Exception ignored) {}
        sockets.clear(); io.shutdownNow(); deadlines.shutdownNow();
        if (secret != null) Arrays.fill(secret, (byte)0);
        if (wake != null && wake.isHeld()) wake.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
