package org.petero.droidfish.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/** A chess server on the loopback interface, as chess.py behaves with one port for
 *  all engines. With "relay" set it is a relay with this server behind it. */
public final class FakeChessServer implements AutoCloseable {
    public String token = "";
    public String keyStore = "";            // Use TLS with this certificate
    /** Close this many connections when the first data comes, as chess.py does
     *  with clients that do not start TLS. */
    public volatile int closeSilently = 0;
    public String refusal = "";             // "address", "full", or "silently"
    public List<String> engines = Arrays.asList("Dragon", "Stockfish");
    public boolean engineStarts = true;
    public String relay = "";               // Session served by the relay
    public String relayError = "";
    public final List<String> received = Collections.synchronizedList(new ArrayList<>());

    private final ServerSocket socket;
    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<>());

    public FakeChessServer() throws IOException {
        this(0);
    }

    public FakeChessServer(int port) throws IOException {
        socket = new ServerSocket(port, 20, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    Socket s = socket.accept();
                    clients.add(s);
                    Thread client = new Thread(() -> serve(s));
                    client.setDaemon(true);
                    client.start();
                }
            } catch (IOException ignore) {
            }
        });
        t.setDaemon(true);
        t.start();
    }

    public int port() {
        return socket.getLocalPort();
    }

    @Override
    public void close() throws IOException {
        socket.close();
        for (Socket s : clients.toArray(new Socket[0]))
            s.close();
    }

    public static String fingerprint(String keyStore) throws Exception {
        byte[] der = load(keyStore).getCertificate(keyStore).getEncoded();
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(der))
            sb.append(sb.length() == 0 ? "" : ":").append(String.format("%02X", b));
        return sb.toString();
    }

    private static KeyStore load(String name) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = FakeChessServer.class.getResourceAsStream("/test-" + name + ".p12")) {
            ks.load(in, "testing".toCharArray());
        }
        return ks;
    }

    private Socket startTls(Socket s) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(load(keyStore), "testing".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf.getKeyManagers(), null, null);
        SSLSocket tls = (SSLSocket)context.getSocketFactory().createSocket(s, null, s.getPort(), true);
        tls.setUseClientMode(false);
        tls.startHandshake();
        return tls;
    }

    private static void send(Socket s, String line) throws IOException {
        s.getOutputStream().write((line + "\n").getBytes());
    }

    private static String rawLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int b; (b = in.read()) != -1 && b != '\n'; )
            sb.append((char)b);
        return sb.toString();
    }

    private void serve(Socket tcp) {
        try (Socket s = tcp) {
            if (closeSilently > 0) {
                closeSilently--;
                s.getInputStream().read(new byte[1000]);
                return;
            }
            if (!relay.isEmpty()) {
                String hello = rawLine(s.getInputStream());
                received.add(hello);
                if (!relayError.isEmpty() || !hello.equals("SESSION " + relay + " client")) {
                    send(s, relayError.isEmpty() ? "ERROR unknown session" : relayError);
                    return;
                }
                send(s, "CONNECTED");
                if (!keyStore.isEmpty())
                    send(s, "TLS_READY");
            }
            talk(keyStore.isEmpty() ? s : startTls(s));
        } catch (Exception ignore) {
        }
    }

    private void talk(Socket s) throws IOException {
        if (!refusal.isEmpty()) {
            if (!"silently".equals(refusal))
                send(s, "info string Chess-UCI-Server refused " + refusal);
            return;
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
        if (token.isEmpty()) {
            send(s, "info string Chess-UCI-Server auth disabled");
        } else {
            send(s, "AUTH_REQUIRED");
            String login = in.readLine();
            received.add(login);
            if (!("AUTH " + token).equals(login)) {
                send(s, "AUTH_FAIL");
                return;
            }
            send(s, "AUTH_OK");
        }
        for (String line; (line = in.readLine()) != null; ) {
            received.add(line);
            if (line.equals("ENGINE_LIST")) {
                for (String engine : engines)
                    send(s, "ENGINE " + engine);
                send(s, "ENGINES_END");
            } else if (line.startsWith("SELECT_ENGINE ")) {
                if (!engines.contains(line.substring(14))) {
                    send(s, "ENGINE_ERROR unknown engine");
                    return;
                }
                send(s, "ENGINE_SELECTED");
                if (!engineStarts)
                    return;
            } else if (line.equals("uci")) {
                send(s, "id name Test engine 1");
                send(s, "uciok");
            } else if (line.equals("isready")) {
                send(s, "readyok");
            } else if (line.equals("quit")) {
                return;
            }
        }
    }
}
