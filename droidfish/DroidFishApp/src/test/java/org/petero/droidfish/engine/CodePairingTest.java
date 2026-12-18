package org.petero.droidfish.engine;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.math.BigInteger;
import java.security.MessageDigest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.petero.droidfish.engine.ServerLink.Failure;
import org.petero.droidfish.engine.ServerLink.Problem;

import static org.mockito.Mockito.mock;

/** Pairing by a code typed into the app: the key exchange, which must compute
 *  what chess.py computes, and what a wrong code or a listener gets. */
public class CodePairingTest {
    private static final String FINGERPRINT =
            "abababababababababababababababababababababababababababababababab";
    // The same exchange as in test_pairing.py of the server
    private static final String CODE = "482913";
    private static final BigInteger CLIENT_EXPONENT = new BigInteger("1234567890ABCDEF1234567890ABCDEF", 16);
    private static final BigInteger SERVER_EXPONENT = new BigInteger("FEDCBA0987654321FEDCBA0987654321", 16);
    private static final String SERVER_PROOF =
            "1c0233821dcc8378668f9f19ea2970facd8c3984a4a898f56362534e84e772fe";
    private static final String CLIENT_PROOF =
            "f26cdac4e03d1f179d225a7e340db397bbe85be06bb295dbe0e5c7157047680a";

    private FakeChessServer server;

    @Before public void setUp() throws Exception {
        server = new FakeChessServer();
        server.token = "secret";
        server.keyStore = "server";
        server.pairingCode = CODE;
        server.pairingPayload = "{\"type\":\"chess-uci-server\",\"token\":\"secret \u00e9\"}";
    }

    @After public void tearDown() throws Exception {
        server.close();
    }

    private static String digest(BigInteger n) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(n.toString(16).getBytes("UTF-8"));
        return CodePairing.hex(hash).substring(0, 16);
    }

    @Test public void groupIsTheOneOfTheServer() throws Exception {
        assertEquals("e71e1291", digest(CodePairing.P).substring(0, 8));
        assertEquals("9c3e1f5523074f9b", digest(CodePairing.M));
        assertEquals("f78c4c3dc3d3c958", digest(CodePairing.N));
        for (BigInteger element : new BigInteger[]{CodePairing.G, CodePairing.M, CodePairing.N})
            assertEquals(BigInteger.ONE, element.modPow(CodePairing.Q, CodePairing.P));
    }

    @Test public void computesWhatTheServerComputes() {
        BigInteger secret = CodePairing.secret(CODE);
        BigInteger serverMessage = CodePairing.message(secret, SERVER_EXPONENT, CodePairing.N);
        CodePairing app = new CodePairing(CODE, CLIENT_EXPONENT);
        assertEquals(CLIENT_PROOF, app.confirm(serverMessage.toString(16), SERVER_PROOF, FINGERPRINT));

        BigInteger shared = CodePairing.shared(secret, SERVER_EXPONENT,
                new BigInteger(app.message(), 16), CodePairing.M);
        assertArrayEquals(new String[]{SERVER_PROOF, CLIENT_PROOF}, CodePairing.proofs(
                secret, new BigInteger(app.message(), 16), serverMessage, shared, FINGERPRINT));
    }

    @Test public void serverThatDoesNotKnowTheCodeIsNotConfirmed() {
        BigInteger other = CodePairing.secret("482914");
        CodePairing app = new CodePairing(CODE, CLIENT_EXPONENT);
        BigInteger client = new BigInteger(app.message(), 16);
        BigInteger message = CodePairing.message(other, SERVER_EXPONENT, CodePairing.N);
        BigInteger shared = CodePairing.shared(other, SERVER_EXPONENT, client, CodePairing.M);
        String proof = CodePairing.proofs(other, client, message, shared, FINGERPRINT)[0];
        assertNull(app.confirm(message.toString(16), proof, FINGERPRINT));

        // The right code, but another certificate than the one the app saw
        BigInteger secret = CodePairing.secret(CODE);
        message = CodePairing.message(secret, SERVER_EXPONENT, CodePairing.N);
        assertNull(app.confirm(message.toString(16), SERVER_PROOF, FINGERPRINT.replace('a', 'c')));
        assertNotNull(app.confirm(message.toString(16), SERVER_PROOF, FINGERPRINT));
    }

    @Test public void messagesOutsideTheGroupAreRefused() {
        CodePairing app = new CodePairing(CODE, CLIENT_EXPONENT);
        BigInteger p = CodePairing.P;
        String[] bad = {"0", "1", p.subtract(BigInteger.ONE).toString(16), p.toString(16),
                        p.add(BigInteger.valueOf(2)).toString(16),
                        p.subtract(BigInteger.valueOf(2)).toString(16), // Not a square
                        "-4", "zz", ""};
        for (String message : bad)
            assertNull(message, app.confirm(message, SERVER_PROOF, FINGERPRINT));
    }

    @Test public void messageDiffersEachTime() {
        assertNotEquals(new CodePairing(CODE).message(), new CodePairing(CODE).message());
    }

    private String pair(String code) throws Failure {
        return ServerLink.forPairing("127.0.0.1", server.port(), 5000,
                                     mock(NetworkFileLogger.class)).pair(code);
    }

    private void assertFails(Problem problem, String code) {
        try {
            pair(code);
            fail("paired");
        } catch (Failure f) {
            assertEquals(f.getMessage(), problem, f.problem);
        }
    }

    @Test public void rightCodeGetsThePairingDataOnce() throws Exception {
        assertEquals(server.pairingPayload, pair(CODE));
        assertFails(Problem.PAIRING_CLOSED, CODE);
        for (String line : server.received.toArray(new String[0]))
            if (line.contains(CODE) || line.contains("secret"))
                fail("sent: " + line);
    }

    @Test public void wrongCodeGetsNothingAndUsesATry() {
        assertFails(Problem.PAIRING_WRONG_CODE, "000000");
        assertEquals(4, server.pairingTries);
        server.pairingTries = 0;
        assertFails(Problem.PAIRING_CLOSED, CODE);
    }

    @Test public void someoneInBetweenIsNotTrusted() throws Exception {
        // The server proves the code for its own certificate; the app saw another
        server.pairingFingerprint = FakeChessServer.fingerprint("other");
        assertFails(Problem.PAIRING_WRONG_CODE, CODE);
    }

    @Test public void serversThatCannotPair() throws Exception {
        server.pairingCode = "";
        assertFails(Problem.PAIRING_CLOSED, CODE);
        server.pairingCode = null; // From before pairing by code
        assertFails(Problem.PAIRING_UNSUPPORTED, CODE);
        server.token = ""; // No login
        assertFails(Problem.PAIRING_UNSUPPORTED, CODE);
        server.keyStore = ""; // No encryption
        assertFails(Problem.ENCRYPTION_FAILED, CODE);
        server.close();
        assertFails(Problem.REFUSED, CODE);
    }

    @Test(expected = IllegalStateException.class)
    public void linkForPairingNeverLogsIn() throws Exception {
        ServerLink.forPairing("127.0.0.1", server.port(), 5000, mock(NetworkFileLogger.class)).login();
    }

    @Test(expected = IllegalStateException.class)
    public void otherLinksDoNotPair() throws Exception {
        String[] lines = {"NETE", "127.0.0.1", Integer.toString(server.port()), "tls"};
        new ServerLink(NetworkProfile.parse(lines), null, 5000, mock(NetworkFileLogger.class)).pair(CODE);
    }
}
