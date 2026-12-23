package com.vyperia.phonecloner;

import android.Manifest;
import android.content.Context;
import android.net.*;
import android.net.wifi.*;
import android.os.Build;
import android.os.Handler;
import java.io.Closeable;
import java.io.IOException;
import java.net.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** User-selected local-only Wi-Fi. Never enables Internet tethering or binds the process. */
final class DirectWifi {
    private DirectWifi() {}
    static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) return new String[]{Manifest.permission.NEARBY_WIFI_DEVICES};
        if (Build.VERSION.SDK_INT >= 31) return new String[]{Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION};
        return new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }

    static final class Credentials {
        final String ssid, password;
        final boolean wpa3;
        Credentials(String ssid, String password, boolean wpa3) throws IOException {
            if (ssid == null || ssid.isEmpty() || ssid.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 32
                    || password == null || password.length() < 8 || password.length() > 63
                    || ssid.codePoints().anyMatch(Character::isISOControl)
                    || password.codePoints().anyMatch(Character::isISOControl))
                throw new IOException("Direct Wi-Fi details are invalid");
            this.ssid = ssid; this.password = password; this.wpa3 = wpa3;
        }
        Uri attach(Uri code) {
            return code.buildUpon().appendQueryParameter("wifi", ssid).appendQueryParameter("pass", password)
                    .appendQueryParameter("wpa", wpa3 ? "3" : "2").build();
        }
        static Credentials read(Uri code) throws IOException {
            if (!code.isHierarchical()) return null;
            String name = code.getQueryParameter("wifi");
            if (name == null) return null;
            String security = code.getQueryParameter("wpa");
            if (!"2".equals(security) && !"3".equals(security)) throw new IOException("Direct Wi-Fi details are invalid");
            return new Credentials(name, code.getQueryParameter("pass"), "3".equals(security));
        }
    }

    static final class Host implements Closeable {
        private final CountDownLatch ready = new CountDownLatch(1);
        private final Runnable stopped;
        private WifiManager.LocalOnlyHotspotReservation reservation;
        private String error;
        private boolean closed;
        Host(Runnable stopped) { this.stopped = stopped; }
        void start(Context context, Handler handler) throws IOException {
            WifiManager wlan = context.getApplicationContext().getSystemService(WifiManager.class);
            if (wlan == null) throw new IOException("Direct Wi-Fi is not available on this phone");
            if (Build.VERSION.SDK_INT >= 33) {
                if (context.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    throw new IOException("Direct Wi-Fi requires Nearby devices permission");
            } else if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                throw new IOException("Direct Wi-Fi requires location permission on this Android version");
            }
            try {
                wlan.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                    @Override public void onStarted(WifiManager.LocalOnlyHotspotReservation value) {
                        synchronized (Host.this) {
                            if (closed) value.close();
                            else reservation = value;
                        }
                        ready.countDown();
                    }
                    @Override public void onStopped() {
                        boolean notify;
                        synchronized (Host.this) {
                            notify = !closed && reservation != null;
                            reservation = null; error = "Direct Wi-Fi stopped";
                        }
                        ready.countDown();
                        if (notify) stopped.run();
                    }
                    @Override public void onFailed(int reason) {
                        synchronized (Host.this) { error = "Direct Wi-Fi could not start"; }
                        ready.countDown();
                    }
                }, handler);
            } catch (SecurityException denied) { throw new IOException("Direct Wi-Fi permission was denied");
            } catch (RuntimeException denied) { throw new IOException("Direct Wi-Fi could not start"); }
        }
        Credentials await() throws Exception {
            if (!ready.await(25, TimeUnit.SECONDS)) throw new IOException("Direct Wi-Fi could not start");
            synchronized (this) {
                if (reservation == null) throw new IOException(error == null ? "Direct Wi-Fi could not start" : error);
                if (Build.VERSION.SDK_INT >= 30) {
                    SoftApConfiguration config = reservation.getSoftApConfiguration();
                    if (config == null) throw new IOException("Direct Wi-Fi could not start");
                    int security = config.getSecurityType();
                    if (security != SoftApConfiguration.SECURITY_TYPE_WPA2_PSK
                            && security != SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION
                            && security != SoftApConfiguration.SECURITY_TYPE_WPA3_SAE)
                        throw new IOException("Direct Wi-Fi could not start");
                    return new Credentials(config.getSsid(), config.getPassphrase(), security == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE);
                }
                WifiConfiguration config = reservation.getWifiConfiguration();
                if (config == null) throw new IOException("Direct Wi-Fi could not start");
                return new Credentials(unquote(config.SSID), unquote(config.preSharedKey), false);
            }
        }
        @Override public void close() {
            synchronized (this) {
                closed = true;
                if (reservation != null) { reservation.close(); reservation = null; }
            }
            ready.countDown();
        }
    }
    private static String unquote(String value) {
        return value != null && value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"") ? value.substring(1, value.length() - 1) : value;
    }

    static final class Join implements Closeable {
        private final ConnectivityManager manager;
        private final CountDownLatch ready = new CountDownLatch(1);
        private Network network;
        private ConnectivityManager.NetworkCallback callback;
        private boolean closed, lost;
        Join(Context ctx) { manager = ctx.getSystemService(ConnectivityManager.class); }
        void start(Credentials details) throws IOException {
            if (Build.VERSION.SDK_INT < 29 || manager == null) throw new IOException("Join the direct hotspot in Wi-Fi settings first");
            try {
                WifiNetworkSpecifier.Builder spec = new WifiNetworkSpecifier.Builder().setSsid(details.ssid);
                if (details.wpa3) spec.setWpa3Passphrase(details.password); else spec.setWpa2Passphrase(details.password);
                NetworkRequest request = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec.build()).build();
                synchronized (this) {
                    if (closed) throw new IOException("Direct Wi-Fi stopped");
                    callback = new ConnectivityManager.NetworkCallback() {
                        @Override public void onAvailable(Network value) {
                            synchronized (Join.this) {
                                if (!closed && !lost) network = value;
                            }
                            ready.countDown();
                        }
                        @Override public void onUnavailable() {
                            synchronized (Join.this) { lost = true; network = null; }
                            ready.countDown();
                        }
                        @Override public void onLost(Network value) {
                            synchronized (Join.this) {
                                if (value.equals(network)) { lost = true; network = null; }
                            }
                            ready.countDown();
                        }
                    };
                    manager.requestNetwork(request, callback, 45_000);
                }
            } catch (RuntimeException denied) { throw new IOException("Direct Wi-Fi join failed; join in Wi-Fi settings or use shared Wi-Fi"); }
        }
        Network await() throws Exception {
            if (!ready.await(47, TimeUnit.SECONDS)) throw new IOException("Direct Wi-Fi join failed; join in Wi-Fi settings or use shared Wi-Fi");
            synchronized (this) {
                if (closed || lost || network == null) throw new IOException("Direct Wi-Fi join failed; join in Wi-Fi settings or use shared Wi-Fi");
                return network;
            }
        }
        @Override public synchronized void close() {
            closed = true; ready.countDown();
            if (callback != null) {
                try { manager.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) {}
                callback = null; network = null;
            }
        }
    }

    static Network existingWifi(Context ctx, Credentials details) {
        WifiManager wifi = ctx.getApplicationContext().getSystemService(WifiManager.class);
        ConnectivityManager manager = ctx.getSystemService(ConnectivityManager.class);
        if (wifi == null || manager == null) return null;
        try {
            WifiInfo info = wifi.getConnectionInfo();
            if (info == null || !details.ssid.equals(unquote(info.getSSID()))) return null;
            Network active = manager.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities cap = manager.getNetworkCapabilities(active);
                if (cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return active;
            }
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities cap = manager.getNetworkCapabilities(network);
                if (cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && !cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return network;
            }
        } catch (RuntimeException ignored) {}
        return null;
    }
    static Network singleWifiAfterManualJoin(Context ctx) {
        ConnectivityManager manager = ctx.getSystemService(ConnectivityManager.class);
        if (manager == null) return null;
        Network only = null;
        try {
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities cap = manager.getNetworkCapabilities(network);
                if (cap == null || !cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                if (only != null && !only.equals(network)) return null;
                only = network;
            }
        } catch (RuntimeException unavailable) { return null; }
        return only;
    }
    static Network matchingWifi(Context ctx, InetAddress address) {
        if (!privatePeer(address)) return null;
        ConnectivityManager manager = ctx.getSystemService(ConnectivityManager.class);
        if (manager == null) return null;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities capability = manager.getNetworkCapabilities(network);
            LinkProperties props = manager.getLinkProperties(network);
            if (capability == null || props == null || !capability.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || capability.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            for (LinkAddress local : props.getLinkAddresses()) {
                InetAddress localAddress = local.getAddress();
                if (localAddress instanceof Inet4Address && samePrefix(localAddress.getAddress(), address.getAddress(), local.getPrefixLength())) return network;
            }
        }
        return null;
    }
    static boolean samePrefix(byte[] a, byte[] b, int bits) {
        if (a.length != b.length || bits <= 0 || bits > a.length * 8) return false;
        int full = bits / 8;
        for (int i = 0; i < full; i++) if (a[i] != b[i]) return false;
        int rest = bits % 8;
        return rest == 0 || (((a[full] ^ b[full]) & (0xff << (8 - rest))) == 0);
    }
    static boolean privatePeer(InetAddress value) {
        return value instanceof Inet4Address && (value.isSiteLocalAddress() || value.isLinkLocalAddress()) && !value.isLoopbackAddress();
    }
    static List<InetAddress> destinations(Context ctx, Network network, InetAddress advertised) {
        LinkedHashSet<InetAddress> candidates = new LinkedHashSet<>();
        if (network != null) {
            ConnectivityManager manager = ctx.getSystemService(ConnectivityManager.class);
            LinkProperties props = manager == null ? null : manager.getLinkProperties(network);
            if (props != null) {
                if (Build.VERSION.SDK_INT >= 30) {
                    InetAddress dhcp = props.getDhcpServerAddress();
                    if (privatePeer(dhcp)) candidates.add(dhcp);
                }
                for (RouteInfo route : props.getRoutes()) {
                    InetAddress gateway = route.getGateway();
                    if (route.isDefaultRoute() && privatePeer(gateway)) candidates.add(gateway);
                }
            }
        }
        if (privatePeer(advertised)) candidates.add(advertised);
        return new ArrayList<>(candidates);
    }
}