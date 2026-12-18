package org.petero.droidfish.engine;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** The app's side of pairing by a code that the server shows and the user types.
 *
 *  The code is short, so it is never sent, not even hashed: whoever sees a hash
 *  of six digits has the digits. Both sides run SPAKE2 instead, a key exchange
 *  that only ends in the same key if both know the code. Someone in the middle
 *  of the connection learns nothing from it and can test one guess per run. The
 *  key also covers the certificate this side saw, so a connection that someone
 *  else decrypts and encrypts again fails as a wrong code does.
 *
 *  The server's side is pair_by_code() in chess.py. Both must compute the same,
 *  which CodePairingTest and test_pairing.py check with the same numbers. */
final class CodePairing {
    static final int DIGITS = 6;

    /** RFC 3526 group 14: a 2048-bit prime P where (P - 1) / 2 is prime as well. */
    static final BigInteger P = new BigInteger(
            "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74" +
            "020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F1437" +
            "4FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
            "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF05" +
            "98DA48361C55D39A69163FA8FD24CF5F83655D23DCA3AD961C62F356208552BB" +
            "9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
            "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF695581718" +
            "3995497CEA956AE515D2261898FA051015728E5A8AACAA68FFFFFFFFFFFFFFFF", 16);
    /** Size of the group that G generates. */
    static final BigInteger Q = P.subtract(BigInteger.ONE).shiftRight(1);
    static final BigInteger G = BigInteger.valueOf(2);
    private static final String LABEL = "Chess-UCI-Server pairing";

    /** Two elements of the group whose logarithm nobody knows: squares of hashes.
     *  The client hides its message with M, the server with N. */
    static final BigInteger M = number("M").modPow(BigInteger.valueOf(2), P);
    static final BigInteger N = number("N").modPow(BigInteger.valueOf(2), P);

    private final BigInteger secret;
    private final BigInteger exponent;
    private final BigInteger message;

    CodePairing(String code) {
        this(code, new BigInteger(Q.bitLength() + 64, new SecureRandom())
                .mod(Q.subtract(BigInteger.ONE)).add(BigInteger.ONE));
    }

    /** @param exponent secret and random, from 1 to Q - 1 */
    CodePairing(String code, BigInteger exponent) {
        this.secret = secret(code);
        this.exponent = exponent;
        this.message = message(secret, exponent, M);
    }

    /** What to send to the server, in hex. */
    String message() {
        return message.toString(16);
    }

    /** Check the answer of the server.
     *  @param fingerprint SHA-256 of the certificate the server showed, in hex
     *  @return the proof to send back, or null if the server does not know the code */
    String confirm(String serverMessage, String serverProof, String fingerprint) {
        BigInteger received;
        try {
            received = new BigInteger(serverMessage, 16);
        } catch (NumberFormatException e) {
            return null;
        }
        BigInteger shared = shared(secret, exponent, received, N);
        if (shared == null)
            return null;
        String[] proofs = proofs(secret, message, received, shared, fingerprint);
        // Compare all of it: the time taken must not tell how much was right
        return MessageDigest.isEqual(proofs[0].getBytes(StandardCharsets.US_ASCII),
                                     serverProof.getBytes(StandardCharsets.US_ASCII))
                ? proofs[1] : null;
    }

    /** A number below P from a text, by SHA-256 in counter mode. */
    private static BigInteger number(String text) {
        byte[] data = new byte[9 * 32];
        for (int i = 0; i < 9; i++)
            System.arraycopy(sha256().digest((LABEL + " " + text + " " + i)
                    .getBytes(StandardCharsets.UTF_8)), 0, data, i * 32, 32);
        return new BigInteger(1, data).mod(P);
    }

    /** The exponent that stands for the code. */
    static BigInteger secret(String code) {
        return number("code " + code).mod(Q);
    }

    /** What one side sends: its Diffie-Hellman value, hidden with the code. */
    static BigInteger message(BigInteger secret, BigInteger exponent, BigInteger hide) {
        return G.modPow(exponent, P).multiply(hide.modPow(secret, P)).mod(P);
    }

    /** The shared value from the message of the other side, or null if that is no
     *  element of the group (which could give away something of the exponent). */
    static BigInteger shared(BigInteger secret, BigInteger exponent, BigInteger received,
                             BigInteger hiddenWith) {
        if (received.compareTo(BigInteger.ONE) <= 0 ||
                received.compareTo(P.subtract(BigInteger.ONE)) >= 0 ||
                !received.modPow(Q, P).equals(BigInteger.ONE))
            return null;
        BigInteger unhidden = received.multiply(hiddenWith.modPow(Q.subtract(secret), P)).mod(P);
        return unhidden.modPow(exponent, P);
    }

    /** {proof of the server, proof of the client} that both have the same key. */
    static String[] proofs(BigInteger secret, BigInteger clientMessage, BigInteger serverMessage,
                           BigInteger shared, String fingerprint) {
        MessageDigest transcript = sha256();
        byte[][] parts = {
            LABEL.getBytes(StandardCharsets.UTF_8), bytes(clientMessage), bytes(serverMessage),
            bytes(shared), bytes(secret), fingerprint.getBytes(StandardCharsets.UTF_8),
        };
        for (byte[] part : parts) {
            transcript.update(new byte[] { (byte)(part.length >>> 24), (byte)(part.length >>> 16),
                                           (byte)(part.length >>> 8), (byte)part.length });
            transcript.update(part);
        }
        byte[] key = transcript.digest();
        return new String[] { hex(hmac(key, "server")), hex(hmac(key, "client")) };
    }

    /** The number in 256 bytes, most significant first. */
    private static byte[] bytes(BigInteger n) {
        byte[] raw = n.toByteArray(); // May have a leading zero for the sign
        byte[] result = new byte[256];
        int length = Math.min(raw.length, result.length);
        System.arraycopy(raw, raw.length - length, result, result.length - length, length);
        return result;
    }

    private static byte[] hmac(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e); // Every Android and Java has it
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data)
            sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return sb.toString();
    }

    /** The bytes of a hex text, or null if it is none. */
    static byte[] unhex(String text) {
        if (text.length() % 2 != 0)
            return null;
        byte[] data = new byte[text.length() / 2];
        for (int i = 0; i < data.length; i++) {
            int high = Character.digit(text.charAt(2 * i), 16);
            int low = Character.digit(text.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0)
                return null;
            data[i] = (byte)(high << 4 | low);
        }
        return data;
    }
}
