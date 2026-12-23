package com.vyperia.phonecloner;

import java.io.IOException;
import java.net.InetAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public class DirectWifiTest {
    @Test public void restrictsSocketRoutesToThePeerSubnet() throws Exception {
        byte[] local = InetAddress.getByName("192.168.43.23").getAddress();
        assertTrue(DirectWifi.samePrefix(local, InetAddress.getByName("192.168.43.1").getAddress(), 24));
        assertFalse(DirectWifi.samePrefix(local, InetAddress.getByName("192.168.44.1").getAddress(), 24));
        assertFalse(DirectWifi.samePrefix(local, InetAddress.getByName("8.8.8.8").getAddress(), 0));
        assertTrue(DirectWifi.samePrefix(local, InetAddress.getByName("192.168.43.127").getAddress(), 25));
        assertFalse(DirectWifi.samePrefix(local, InetAddress.getByName("192.168.43.128").getAddress(), 25));
        assertFalse(DirectWifi.samePrefix(local, new byte[16], 24));
    }
    @Test public void onlyLocalIPv4PeersAreCandidates() throws Exception {
        assertTrue(DirectWifi.privatePeer(InetAddress.getByName("192.168.43.1")));
        assertTrue(DirectWifi.privatePeer(InetAddress.getByName("10.109.241.171")));
        assertFalse(DirectWifi.privatePeer(InetAddress.getByName("8.8.8.8")));
        assertFalse(DirectWifi.privatePeer(InetAddress.getByName("127.0.0.1")));
        assertFalse(DirectWifi.privatePeer(null));
        assertFalse(DirectWifi.privatePeer(InetAddress.getByName("::1")));
    }
    @Test public void rejectsUnsafeHotspotFields() throws Exception {
        DirectWifi.Credentials valid = new DirectWifi.Credentials("Phone hotspot","test-passphrase",false);
        assertEquals("Phone hotspot", valid.ssid);
        assertFalse(valid.wpa3);
        assertThrows(IOException.class, () -> new DirectWifi.Credentials("", "password123", false));
        assertThrows(IOException.class, () -> new DirectWifi.Credentials("test", "short", false));
        assertThrows(IOException.class, () -> new DirectWifi.Credentials("test\ntrick", "password123", false));
    }
}