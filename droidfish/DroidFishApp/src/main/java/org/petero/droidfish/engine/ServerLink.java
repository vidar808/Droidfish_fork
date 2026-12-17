package org.petero.droidfish.engine;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import org.petero.droidfish.engine.NetworkProfile.Route;
import org.petero.droidfish.engine.NetworkProfile.RouteKind;

import android.util.Log;

/** One connection to a chess server: the socket, encryption, the relay, login
 *  and the choice of engine.
 *
 *  Playing (NetworkEngine), the connection test (RouteTest) and the list of
 *  engines all use this class, so a route that passes the test also works in a
 *  game. Every method throws {@link Failure}, which tells what went wrong. */
public final class ServerLink implements Closeable {
    /** Why a connection failed. */
    public enum Problem {
        /** No address to connect to. */
        NOT_CONFIGURED,
        /** The host name does not exist. */
        UNKNOWN_HOST,
        /** Nothing answered at the address. */
        UNREACHABLE,
        /** A computer answered, but no program listens on the port. */
        REFUSED,
        /** The server certificate is not the one trusted when pairing. */
        CERTIFICATE_CHANGED,
        /** No certificate has been trusted yet. */
        CERTIFICATE_UNKNOWN,
        /** The server does not speak TLS, or not a version this device knows. */
        ENCRYPTION_FAILED,
        /** The server speaks only TLS, and the profile does not ask for it. */
        ENCRYPTION_NEEDED,
        /** The server rejected the token or PSK. */
        LOGIN_FAILED,
        /** The server wants a token or PSK, and the profile has none. */
        LOGIN_MISSING,
        /** The server said that it does not accept this device's address. */
        NOT_ALLOWED,
        /** The server said that it has no room for another client. */
        SERVER_FULL,
        /** The server closed the connection without giving a reason. */
        CLOSED,
        /** Connected, but no answer that makes sense. */
        NO_ANSWER,
        /** The server does not offer the engine. */
        ENGINE_MISSING,
        /** The relay works, but the server is not connected to it. */
        RELAY_NO_SERVER,
        /** The server is connected to the relay and serving another client. */
        RELAY_IN_USE,
        /** The relay gave another error. */
        RELAY_ERROR,
        /** The server did not start TLS through the relay. */
        RELAY_NO_ENCRYPTION,
        /** close() was called. */
        CANCELLED,
    }

    public static final class Failure extends IOException {
        public final Problem problem;
        /** The route that failed, or null. */
        public final Route route;
        /** Fingerprint of the certificate the server showed, or "". */
        public final String fingerprint;

        Failure(Problem problem, Route route, String detail, Throwable cause) {
            this(problem, route, detail, cause, "");
        }

        private Failure(Problem problem, Route route, String detail, Throwable cause,
                        String fingerprint) {
            super(detail, cause);
            this.problem = problem;
            this.route = route;
            this.fingerprint = fingerprint;
        }
    }

    /** Finds the server on the local network by its announced name. */
    public interface Finder {
        /** The current address, or null if it was not found in time. */
        InetSocketAddress find(String serviceName, long timeoutMs);
    }

    private static final String TAG = "NetworkEngine";

    static final String NO_AUTH_GREETING = "info string Chess-UCI-Server auth disabled";
    /** Followed by the reason: "address" or "full". */
    static final String REFUSED_GREETING = "info string Chess-UCI-Server refused ";

    /** How long to wait for an AUTH_REQUIRED greeting. An old server without login
     *  sends nothing until the client sends a command. */
    private static final int GREETING_TIMEOUT_MS = 3000;
    private static final long FIND_TIMEOUT_MS = 1500;
    private static final int MAX_REPLY_LINES = 1000;

    private final NetworkProfile profile;
    private final Finder finder;
    private final int replyTimeoutMs;
    private final NetworkFileLogger fileLog;

    private volatile Route route;
    private volatile boolean closed;
    /** The TCP socket, also while connecting: closing it aborts any step. */
    private volatile Socket tcpSocket;
    /** The socket to use: tcpSocket, or TLS on top of it. */
    private volatile Socket socket;
    private volatile String presentedFingerprint = "";
    private BufferedReader in;
    private OutputStream out;
    /** The first line of the server has been handled. */
    private boolean greeted;
    /** A line read by login() that belongs to the engine. */
    private String pushedBack;

    /** @param replyTimeoutMs read timeout during connection, login and engine choice */
    public ServerLink(NetworkProfile profile, Finder finder, int replyTimeoutMs) {
        this(profile, finder, replyTimeoutMs, NetworkFileLogger.getInstance());
    }

    ServerLink(NetworkProfile profile, Finder finder, int replyTimeoutMs,
               NetworkFileLogger fileLog) {
        this.fileLog = fileLog;
        this.profile = profile;
        this.finder = finder;
        this.replyTimeoutMs = replyTimeoutMs;
    }

    /** The route in use, with the address that was found if it was MDNS. */
    public Route route() {
        return route;
    }

    // ---------------------------------------------------------------
    // Connecting
    // ---------------------------------------------------------------

    /** Try each route once, in order, and keep the first that connects.
     *  If none does, the failure that says most about the cause is thrown. */
    public void openAny() throws Failure {
        Failure best = null;
        for (Route r : profile.routes()) {
            try {
                open(r);
                return;
            } catch (Failure e) {
                if (e.problem == Problem.CANCELLED)
                    throw e;
                if (best == null || weight(e.problem) > weight(best.problem))
                    best = e;
            }
        }
        throw best != null ? best : new Failure(Problem.NOT_CONFIGURED, null, "No server address", null);
    }

    /** How much a failure says: an answer from the server more than silence. */
    static int weight(Problem problem) {
        switch (problem) {
        case NOT_CONFIGURED: case UNKNOWN_HOST: case UNREACHABLE: case CANCELLED:
            return 0;
        case REFUSED: case RELAY_ERROR:
            return 1;
        case RELAY_NO_SERVER: case RELAY_IN_USE: case NO_ANSWER: case CLOSED:
            return 2;
        default:
            return 3;
        }
    }

    /** Connect by one route. After a failure another route can be tried. */
    public void open(Route r) throws Failure {
        route = r;
        presentedFingerprint = "";
        greeted = false;
        pushedBack = null;
        log("Trying " + r + (profile.tls ? " (TLS)" : ""));
        try {
            Socket s;
            if (r.kind == RouteKind.RELAY) {
                s = openRelay(r);
            } else {
                if (r.kind == RouteKind.MDNS)
                    r = route = find(r);
                s = openTcp(r);
                if (profile.tls)
                    s = startTls(s, r);
            }
            socket = s;
            checkClosed();
            in = new BufferedReader(new InputStreamReader(s.getInputStream()), 8192);
            out = s.getOutputStream();
            log("Connected by " + r);
        } catch (Failure e) {
            closeQuietly(tcpSocket);
            log("Failed by " + r + ": " + e.problem + " (" + e.getMessage() + ")");
            throw e;
        } catch (IOException e) {
            closeQuietly(tcpSocket);
            throw failure(Problem.CLOSED, e);
        }
    }

    private Route find(Route r) throws Failure {
        InetSocketAddress found = finder == null ? null : finder.find(profile.mdnsName, FIND_TIMEOUT_MS);
        checkClosed();
        if (found == null)
            throw failure(Problem.UNKNOWN_HOST, null, "Not announced on this network");
        String address = found.getAddress() != null ? found.getAddress().getHostAddress()
                                                    : found.getHostName();
        return new Route(RouteKind.MDNS, address, found.getPort(), r.timeoutMs);
    }

    private Socket openTcp(Route r) throws Failure {
        if (r.host.isEmpty() || r.port <= 0)
            throw failure(Problem.NOT_CONFIGURED, null, "No server address");
        checkClosed();
        // Try every address the name resolves to, IPv4 first. A Tailscale name, for
        // example, also has an IPv6 address the server may not listen on.
        List<InetAddress> addresses = new ArrayList<>();
        try {
            InetAddress[] resolved = InetAddress.getAllByName(r.host);
            for (InetAddress a : resolved)
                if (a instanceof Inet4Address) addresses.add(a);
            for (InetAddress a : resolved)
                if (!(a instanceof Inet4Address)) addresses.add(a);
        } catch (UnknownHostException e) {
            throw failure(Problem.UNKNOWN_HOST, e);
        } catch (SecurityException e) {
            throw failure(Problem.UNREACHABLE, e);
        }
        Failure last = null;
        for (InetAddress address : addresses) {
            Socket s = new Socket();
            tcpSocket = s;
            try {
                checkClosed();
                s.connect(new InetSocketAddress(address, r.port), r.timeoutMs);
                checkClosed();
                s.setTcpNoDelay(true);
                s.setSoTimeout(replyTimeoutMs);
                return s;
            } catch (IOException | SecurityException e) {
                closeQuietly(s);
                checkClosed(); // Do not try further addresses
                Failure f = failure(isRefusal(e) ? Problem.REFUSED : Problem.UNREACHABLE, e);
                if (last == null || weight(f.problem) > weight(last.problem))
                    last = f;
            }
        }
        throw last != null ? last : failure(Problem.UNKNOWN_HOST, null, r.host);
    }

    /** True if a computer rejected the connection, false if nothing answered.
     *  Java reports both as ConnectException; only the text tells them apart. */
    private static boolean isRefusal(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String msg = t.getMessage();
            if (msg != null && (msg.contains("ECONNREFUSED") ||
                                msg.toLowerCase(Locale.ROOT).contains("connection refused")))
                return true;
        }
        return false;
    }

    /** Start TLS on a connected socket. The certificate must have the fingerprint
     *  trusted when pairing: without that check, encryption alone would not protect
     *  the access token from someone in between. */
    private Socket startTls(Socket plain, Route r) throws Failure {
        final String trusted = profile.fingerprint;
        TrustManager[] trustManagers = {
            new X509TrustManager() {
                @Override
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                @Override
                public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                @Override
                public void checkServerTrusted(X509Certificate[] certs, String authType)
                        throws CertificateException {
                    if (certs == null || certs.length == 0)
                        throw new CertificateException("No certificate");
                    presentedFingerprint = fingerprintOf(certs[0]);
                    if (trusted.isEmpty())
                        throw new CertificateException("Certificate not trusted yet");
                    if (!trusted.equalsIgnoreCase(presentedFingerprint))
                        throw new CertificateException("Certificate changed");
                }
            }
        };
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustManagers, new SecureRandom());
            SSLSocket tls = (SSLSocket)context.getSocketFactory().createSocket(
                    plain, r.host, r.port, true);
            // TLSv1.3 is not supported before Android 10; enabling it there throws
            List<String> protocols = new ArrayList<>();
            for (String p : tls.getSupportedProtocols())
                if ("TLSv1.2".equals(p) || "TLSv1.3".equals(p))
                    protocols.add(p);
            tls.setEnabledProtocols(protocols.toArray(new String[0]));
            tls.startHandshake();
            checkClosed();
            return tls;
        } catch (Failure e) {
            throw e;
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            checkClosed();
            if (!presentedFingerprint.isEmpty() && trusted.isEmpty())
                throw failure(Problem.CERTIFICATE_UNKNOWN, e);
            if (!presentedFingerprint.isEmpty() && !trusted.equalsIgnoreCase(presentedFingerprint))
                throw failure(Problem.CERTIFICATE_CHANGED, e);
            if (e instanceof SocketTimeoutException)
                throw failure(Problem.NO_ANSWER, e);
            throw failure(Problem.ENCRYPTION_FAILED, e);
        }
    }

    private static String fingerprintOf(X509Certificate cert) throws CertificateException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                if (sb.length() > 0) sb.append(':');
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new CertificateException(e);
        }
    }

    /** Connect through the relay. Its own lines are always plain text; encryption
     *  is end to end with the server, with the same certificate check as elsewhere. */
    private Socket openRelay(Route r) throws Failure {
        Socket s = openTcp(r);
        try {
            s.getOutputStream().write(("SESSION " + profile.relaySession + " client\n").getBytes());
            String reply = readRawLine(s.getInputStream());
            if (reply == null)
                throw failure(Problem.RELAY_ERROR, null, "Relay closed the connection");
            if (reply.startsWith("ERROR unknown session"))
                throw failure(Problem.RELAY_NO_SERVER, null, reply);
            if (reply.startsWith("ERROR session busy"))
                throw failure(Problem.RELAY_IN_USE, null, reply);
            if (!"CONNECTED".equals(reply))
                throw failure(Problem.RELAY_ERROR, null, printable(reply));
            if (!profile.tls)
                return s;
            // The server announces that it is ready, so that no TLS data reaches it early
            String ready = null;
            try {
                ready = readRawLine(s.getInputStream());
            } catch (SocketTimeoutException ignore) {
            }
            if (!"TLS_READY".equals(ready))
                throw failure(Problem.RELAY_NO_ENCRYPTION, null,
                              "Server did not offer TLS over relay");
            return startTls(s, r);
        } catch (Failure e) {
            throw e;
        } catch (IOException e) {
            checkClosed();
            throw failure(Problem.RELAY_ERROR, e);
        }
    }

    /** Read one line byte by byte. A buffered reader would also take in the data
     *  after the line, which belongs to the server's protocol or to TLS. */
    private static String readRawLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder(64);
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
            if (b != '\r') sb.append((char)b);
            if (sb.length() > 1000)
                break;
        }
        return b == -1 && sb.length() == 0 ? null : sb.toString().trim();
    }

    // ---------------------------------------------------------------
    // Talking to the server
    // ---------------------------------------------------------------

    /** Log in with the token or PSK of the profile, if it has one. */
    public void login() throws Failure {
        if (!profile.hasToken() && !profile.hasPsk())
            return; // If the server wants a login, the first readLine() finds out
        String line;
        try {
            socket.setSoTimeout(GREETING_TIMEOUT_MS);
            line = in.readLine();
        } catch (SocketTimeoutException e) {
            log("Login: no greeting, so the server has no login");
            return;
        } catch (IOException e) {
            throw lost(e);
        } finally {
            setReadTimeout(replyTimeoutMs);
        }
        if (line == null)
            throw ended(null);
        greeted = true;
        checkRefusal(line);
        checkEncryption(line);
        if (!line.trim().startsWith("AUTH_REQUIRED")) {
            if (!NO_AUTH_GREETING.equals(line.trim()))
                pushedBack = line;
            return;
        }
        boolean psk = profile.hasPsk() && ("psk".equals(profile.authMethod) || !profile.hasToken());
        request(psk ? "PSK_AUTH " + profile.psk : "AUTH " + profile.token);
        String reply = reply();
        if (!"AUTH_OK".equals(reply))
            throw failure(Problem.LOGIN_FAILED, null, printable(reply));
        log("Login accepted");
    }

    /** The engines the server offers. Only for a server with one port for all. */
    public List<String> engines() throws Failure {
        request("ENGINE_LIST");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < MAX_REPLY_LINES; i++) {
            String line = reply();
            if ("ENGINES_END".equals(line))
                return names;
            if (line.startsWith("ENGINE "))
                names.add(line.substring(7));
        }
        throw failure(Problem.NO_ANSWER, null, "No list of engines");
    }

    /** Choose the engine. The server starts it. */
    public void select(String engine) throws Failure {
        request("SELECT_ENGINE " + engine);
        String line = reply();
        if (!"ENGINE_SELECTED".equals(line))
            throw failure(Problem.ENGINE_MISSING, null, printable(line));
    }

    /** Ask the engine to identify itself. Returns its name once it is ready. */
    public String engineName() throws Failure {
        request("uci");
        String name = "";
        for (int i = 0; i < MAX_REPLY_LINES; i++) {
            String line = reply();
            if (line.startsWith("id name "))
                name = line.substring(8).trim();
            if ("uciok".equals(line))
                return name;
        }
        throw failure(Problem.NO_ANSWER, null, "No uciok");
    }

    /** The next line, which must come within the reply timeout. */
    private String reply() throws Failure {
        try {
            String line = readLine();
            if (line == null)
                throw ended(null);
            return line.trim();
        } catch (Failure e) {
            throw e;
        } catch (IOException e) {
            throw lost(e);
        }
    }

    /** The next line from the server, or null at the end of the connection. */
    String readLine() throws IOException {
        String line = pushedBack;
        pushedBack = null;
        if (line == null)
            line = in.readLine();
        if (line == null)
            return null;
        checkRefusal(line); // Can come at any time until the engine has started
        if (greeted)
            return line;
        greeted = true;
        if (NO_AUTH_GREETING.equals(line.trim()))
            return readLine();
        if (line.trim().startsWith("AUTH_REQUIRED"))
            throw profile.hasToken() || profile.hasPsk()
                    ? failure(Problem.NO_ANSWER, null, "Login request came too late")
                    : failure(Problem.LOGIN_MISSING, null, "Login needed");
        checkEncryption(line);
        return line;
    }

    /** The first line shows that the server starts TLS: an alert, or through the relay
     *  the announcement that it is ready. */
    private void checkEncryption(String line) throws Failure {
        if (line.startsWith("\u0015") || "TLS_READY".equals(line.trim()))
            throw failure(Problem.ENCRYPTION_NEEDED, null, "Server wants TLS");
    }

    private void checkRefusal(String line) throws Failure {
        if (!line.startsWith(REFUSED_GREETING))
            return;
        String reason = line.substring(REFUSED_GREETING.length()).trim();
        throw failure("full".equals(reason) ? Problem.SERVER_FULL : Problem.NOT_ALLOWED, null, reason);
    }

    /** Send a line that the server answers with reply(). */
    private void request(String line) throws Failure {
        try {
            send(line);
        } catch (IOException e) {
            // A server that refuses says why and closes. Its message may be unread.
            if (!greeted) {
                try {
                    readLine();
                } catch (Failure f) {
                    throw f;
                } catch (IOException ignore) {
                }
            }
            throw lost(e);
        }
    }

    void send(String line) throws IOException {
        out.write((line + "\n").getBytes());
        out.flush();
    }

    /** Read timeout in ms; 0 waits for ever. */
    void setReadTimeout(int timeoutMs) {
        try {
            socket.setSoTimeout(timeoutMs);
        } catch (IOException ignore) { // Closed: the next read reports it
        }
    }

    // ---------------------------------------------------------------
    // Closing and failures
    // ---------------------------------------------------------------

    /** Say goodbye to the engine, then close. Uses the network, so not for the
     *  main thread. */
    void quit() {
        OutputStream os = out;
        if (os != null && !closed) {
            try { os.write("quit\n".getBytes()); os.flush(); } catch (IOException ignore) {}
            closeQuietly(socket);
        }
        close();
    }

    /** Close at once, from any thread. Aborts a step that is in progress.
     *  Only the TCP socket: closing a TLS socket may wait for a write. */
    @Override
    public void close() {
        closed = true;
        closeQuietly(tcpSocket);
    }

    boolean isClosed() {
        return closed;
    }

    private static void closeQuietly(Socket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignore) {}
        }
    }

    private void checkClosed() throws Failure {
        if (closed)
            throw failure(Problem.CANCELLED, null, "Cancelled");
    }

    private Failure lost(IOException e) {
        if (closed)
            return failure(Problem.CANCELLED, e);
        return e instanceof SocketTimeoutException ? failure(Problem.NO_ANSWER, e) : ended(e);
    }

    /** The server ended the connection instead of answering. */
    private Failure ended(IOException e) {
        if (!greeted && !profile.tls && route.kind != RouteKind.RELAY && speaksTls())
            return failure(Problem.ENCRYPTION_NEEDED, e, "Server wants TLS");
        return failure(Problem.CLOSED, e, "Closed instead of an answer");
    }

    /** True if the server shows a certificate. chess.py gives no other sign that it
     *  wants TLS: it closes the connection when it gets anything else. */
    private boolean speaksTls() {
        closeQuietly(tcpSocket);
        try {
            startTls(openTcp(route), route);
            return true;
        } catch (Failure f) {
            return !presentedFingerprint.isEmpty();
        } finally {
            closeQuietly(tcpSocket);
        }
    }

    private Failure failure(Problem problem, Exception cause) {
        return failure(problem, cause, cause.getMessage());
    }

    private Failure failure(Problem problem, Exception cause, String detail) {
        return new Failure(problem, route, detail, cause, presentedFingerprint);
    }

    /** Text from the network, safe to show and log. */
    private static String printable(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length() && i < 200; i++)
            sb.append(Character.isISOControl(text.charAt(i)) ? ' ' : text.charAt(i));
        return sb.toString();
    }

    private void log(String msg) {
        Log.i(TAG, msg);
        fileLog.i(TAG, msg);
    }
}
