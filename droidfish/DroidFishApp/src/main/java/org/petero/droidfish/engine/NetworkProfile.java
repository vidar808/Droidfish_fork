package org.petero.droidfish.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.petero.droidfish.FileUtil;

/** What the app knows about a chess server: the contents of a network engine
 *  file (NETE format), and the routes to the server that follow from it.
 *
 *  Line 0: "NETE"
 *  Line 1: host name or address
 *  Line 2: port
 *  Line 3: "tls" or "notls"
 *  Line 4: access token
 *  Line 5: SHA-256 fingerprint of the server certificate
 *  Line 6: login method: none/token/psk, default token
 *  Line 7: PSK key
 *  Line 8: relay host
 *  Line 9: relay port
 *  Line 10: relay session ID
 *  Line 11: external host
 *  Line 12: mDNS service name
 *  Line 13: engine to select on the server; empty if each engine has its own port
 *  Line 14: Tailscale host
 *  Line 15: external port, default the port on line 2
 *  Lines missing at the end count as empty. */
public final class NetworkProfile {
    /** Ways to reach a server, in the order they are tried. */
    public enum RouteKind { HOME, MDNS, TAILSCALE, INTERNET, RELAY }

    public static final class Route {
        public final RouteKind kind;
        /** Empty for MDNS: looked up when the route is used. */
        public final String host;
        public final int port;
        final int timeoutMs;

        Route(RouteKind kind, String host, int port, int timeoutMs) {
            this.kind = kind;
            this.host = host;
            this.port = port;
            this.timeoutMs = timeoutMs;
        }

        @Override
        public String toString() {
            return kind + (host.isEmpty() ? "" : " " + host + ":" + port);
        }
    }

    public final String host;
    public final int port;
    public final boolean tls;
    public final String token;
    public final String fingerprint;
    public final String authMethod;
    public final String psk;
    public final String relayHost;
    public final int relayPort;
    public final String relaySession;
    public final String externalHost;
    public final int externalPort;
    public final String mdnsName;
    public final String engine;
    public final String tailscaleHost;

    private NetworkProfile(String[] lines) {
        host = line(lines, 1);
        port = port(line(lines, 2));
        tls = "tls".equalsIgnoreCase(line(lines, 3));
        token = line(lines, 4);
        fingerprint = line(lines, 5);
        String method = line(lines, 6);
        authMethod = method.isEmpty() ? "token" : method;
        psk = line(lines, 7);
        relayHost = line(lines, 8);
        relayPort = port(line(lines, 9));
        relaySession = line(lines, 10);
        externalHost = line(lines, 11);
        mdnsName = line(lines, 12);
        engine = line(lines, 13);
        tailscaleHost = line(lines, 14);
        int external = port(line(lines, 15));
        externalPort = external > 0 ? external : port;
    }

    public static NetworkProfile read(String path) throws IOException {
        return parse(FileUtil.readFile(path));
    }

    public static NetworkProfile parse(String[] lines) {
        if (lines.length == 0 || !"NETE".equals(lines[0].trim()))
            lines = new String[0];
        return new NetworkProfile(lines);
    }

    private static String line(String[] lines, int index) {
        return index < lines.length && lines[index] != null ? lines[index].trim() : "";
    }

    /** A valid port number, or 0. */
    private static int port(String text) {
        try {
            int port = Integer.parseInt(text);
            return port >= 1 && port <= 65535 ? port : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    boolean hasToken() {
        return !"none".equals(authMethod) && !token.isEmpty();
    }

    boolean hasPsk() {
        return !"none".equals(authMethod) && !psk.isEmpty();
    }

    /** The configured routes, in the order they are tried. */
    public List<Route> routes() {
        List<Route> routes = new ArrayList<>();
        if (port > 0) {
            if (!host.isEmpty()) {
                RouteKind kind = kindOf(host);
                routes.add(new Route(kind, host, port, timeout(kind)));
            }
            // Finds a server whose address on the home network has changed
            if (!mdnsName.isEmpty())
                routes.add(new Route(RouteKind.MDNS, "", 0, timeout(RouteKind.HOME)));
            if (!tailscaleHost.isEmpty() && !tailscaleHost.equals(host))
                routes.add(new Route(RouteKind.TAILSCALE, tailscaleHost, port,
                                     timeout(RouteKind.TAILSCALE)));
            if (!externalHost.isEmpty() && (!externalHost.equals(host) || externalPort != port))
                routes.add(new Route(RouteKind.INTERNET, externalHost, externalPort,
                                     timeout(RouteKind.INTERNET)));
        }
        if (!relayHost.isEmpty() && relayPort > 0 && !relaySession.isEmpty())
            routes.add(new Route(RouteKind.RELAY, relayHost, relayPort, timeout(RouteKind.RELAY)));
        return Collections.unmodifiableList(routes);
    }

    private static int timeout(RouteKind kind) {
        switch (kind) {
        case TAILSCALE: return 4000;
        case INTERNET:  return 5000;
        case RELAY:     return 10000;
        default:        return 2000;
        }
    }

    /** The kind of route a typed or scanned address belongs to. A name that says
     *  nothing about its network counts as a home network name. */
    static RouteKind kindOf(String host) {
        if (host.toLowerCase(Locale.ROOT).endsWith(".ts.net"))
            return RouteKind.TAILSCALE;
        int[] ip = ipv4(host);
        if (ip == null)
            return RouteKind.HOME;
        if (ip[0] == 100 && ip[1] >= 64 && ip[1] < 128)
            return RouteKind.TAILSCALE;
        boolean home = ip[0] == 10 || ip[0] == 127 ||
                ip[0] == 172 && ip[1] >= 16 && ip[1] < 32 ||
                ip[0] == 192 && ip[1] == 168 ||
                ip[0] == 169 && ip[1] == 254;
        return home ? RouteKind.HOME : RouteKind.INTERNET;
    }

    private static int[] ipv4(String text) {
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4)
            return null;
        int[] ip = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                ip[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
            if (ip[i] < 0 || ip[i] > 255)
                return null;
        }
        return ip;
    }

    /** Routes and settings for the log, without anything that gives access. */
    @Override
    public String toString() {
        return "routes=" + Arrays.toString(routes().toArray()) + " tls=" + tls +
                " login=" + (hasPsk() && "psk".equals(authMethod) ? "psk" : hasToken() ? "token" : "none") +
                " engine=" + engine;
    }
}
