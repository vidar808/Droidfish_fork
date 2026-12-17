package org.petero.droidfish.engine;

import org.junit.Test;
import org.petero.droidfish.engine.NetworkProfile.Route;
import org.petero.droidfish.engine.NetworkProfile.RouteKind;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** Connection files, the routes they give, and the device's own networks. */
public class NetworkProfileTest {
    private static final String[] FULL = {
            "NETE", "192.168.1.20", "9998", "tls", "token", "aa:bb", "token", "", "relay.example",
            "19000", "session", "203.0.113.5", "Stockfish on desk", "Stockfish", "desk.net.ts.net",
            "19998"};

    private static String routes(String... lines) {
        List<String> routes = new ArrayList<>();
        for (Route r : NetworkProfile.parse(lines).routes())
            routes.add(r.toString());
        return routes.toString();
    }

    private static String[] with(int line, String value) {
        String[] lines = FULL.clone();
        lines[line] = value;
        return lines;
    }

    @Test
    public void routesInOrderOfUse() {
        assertEquals("[HOME 192.168.1.20:9998, MDNS, TAILSCALE desk.net.ts.net:9998, " +
                "INTERNET 203.0.113.5:19998, RELAY relay.example:19000]", routes(FULL));
    }

    @Test
    public void shortAndOldFiles() {
        assertEquals("[HOME myhost:4711]", routes("NETE", "myhost", "4711"));
        assertEquals("token", NetworkProfile.parse(new String[]{"NETE", "myhost", "4711"}).authMethod);
        assertEquals("the external port defaults to the local port",
                9998, NetworkProfile.parse(Arrays.copyOf(FULL, 15)).externalPort);
        assertEquals("[]", routes());
        assertEquals("[]", routes("#!/bin/sh", "myhost", "4711"));
        assertEquals("[]", routes("NETE", "myhost", "99999"));
        assertEquals("[]", routes("NETE", "", "4711"));
    }

    @Test
    public void routesThatCannotWorkAreLeftOut() {
        assertFalse(routes(with(10, "")).contains("RELAY"));
        assertFalse(routes(with(9, "0")).contains("RELAY"));
        assertFalse(routes(with(14, "192.168.1.20")).contains("TAILSCALE"));
        String[] same = with(11, "192.168.1.20");
        assertTrue("other port", routes(same).contains("INTERNET"));
        same[15] = "9998";
        assertFalse(routes(same).contains("INTERNET"));
    }

    @Test
    public void kindOfAddress() {
        for (String host : new String[]{"192.168.0.1", "10.0.0.1", "172.31.0.1", "desk", "desk.local"})
            assertEquals(host, RouteKind.HOME, NetworkProfile.kindOf(host));
        for (String host : new String[]{"100.64.0.1", "100.127.255.1", "desk.net.TS.net"})
            assertEquals(host, RouteKind.TAILSCALE, NetworkProfile.kindOf(host));
        for (String host : new String[]{"100.63.0.1", "100.128.0.1", "172.32.0.1", "203.0.113.5"})
            assertEquals(host, RouteKind.INTERNET, NetworkProfile.kindOf(host));
    }

    @Test
    public void logHasNoSecrets() {
        String text = NetworkProfile.parse(FULL).toString();
        assertFalse(text, text.contains("session"));
        assertFalse(text, text.contains("aa:bb"));
        assertTrue(text, text.contains("login=token"));
    }

    private static PhoneNetwork phone(Object... ipPrefixVpn) throws Exception {
        List<PhoneNetwork.Address> list = new ArrayList<>();
        for (int i = 0; i < ipPrefixVpn.length; i += 3)
            list.add(new PhoneNetwork.Address(InetAddress.getByName((String)ipPrefixVpn[i]),
                    (Integer)ipPrefixVpn[i + 1], (Boolean)ipPrefixVpn[i + 2]));
        return new PhoneNetwork(list);
    }

    @Test
    public void homeNetwork() throws Exception {
        InetAddress server = InetAddress.getByName("192.168.1.20");
        assertTrue(phone("192.168.1.5", 24, false).mayReachHome(server));
        assertFalse(phone("192.168.2.5", 24, false).mayReachHome(server));
        assertTrue(phone("192.168.2.5", 16, false).mayReachHome(server));
        assertTrue("unusable prefix", phone("192.168.1.5", 0, false).mayReachHome(server));
        assertFalse("mobile data and a VPN", phone("10.20.30.40", 30, false,
                "192.168.1.5", 24, true).mayReachHome(server));
        assertTrue("unknown", new PhoneNetwork(null).mayReachHome(server));
    }

    @Test
    public void tailscaleAndOffline() throws Exception {
        assertTrue(phone("100.100.1.2", 32, true).tailscaleMayBeOn());
        assertTrue(phone("fd7a:115c:a1e0::1", 128, true).tailscaleMayBeOn());
        assertFalse("mobile network", phone("100.100.1.2", 30, false).tailscaleMayBeOn());
        assertFalse("another VPN", phone("10.8.0.2", 24, true).tailscaleMayBeOn());
        assertTrue(phone().offline());
        assertTrue(phone("fe80::1", 64, false).offline());
        assertFalse(phone("192.168.1.5", 24, false).offline());
        assertFalse(new PhoneNetwork(null).offline());
    }
}
