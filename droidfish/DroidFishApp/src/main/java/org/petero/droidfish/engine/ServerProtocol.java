package org.petero.droidfish.engine;

import java.util.Locale;

/**
 * What a chess-uci-server says beyond plain UCI.
 * <p>
 * A server from December 2026 on ends its AUTH_REQUIRED line with
 * "protocol=N caps=a,b" and repeats that in a "SERVER ..." line of its list
 * of engines. An older server announces nothing: it is version 1 and can do
 * nothing of this.
 */
final class ServerProtocol {
    /** Sent by the app; a server with CAN_PING answers PONG itself, whatever
     *  the engine is doing. */
    static final String PING = "PING";
    static final String PONG = "PONG";
    /** Capability: the server answers PING. */
    static final String CAN_PING = "ping";
    /** Start of a line in which the server, not the engine, tells the client
     *  something, e.g. that it lowered the number of threads. */
    static final String NOTICE = "info string server: ";

    /** Version and capabilities a server announced. */
    static final class Announcement {
        final int version;
        private final String caps;

        Announcement(int version, String caps) {
            this.version = version;
            this.caps = "," + caps + ",";
        }

        boolean has(String capability) {
            return caps.contains("," + capability + ",");
        }
    }

    /** A server that announced nothing. */
    static final Announcement NONE = new Announcement(1, "");

    private ServerProtocol() {
    }

    /** The "protocol=N caps=..." words of an AUTH_REQUIRED or SERVER line.
     *  NONE if the line has none, or they cannot be read. */
    static Announcement parse(String line) {
        if (line == null)
            return NONE;
        int version = -1;
        String caps = "";
        for (String word : line.trim().split("\\s+")) {
            if (word.startsWith("protocol=")) {
                try {
                    version = Integer.parseInt(word.substring(9));
                } catch (NumberFormatException e) {
                    return NONE;
                }
            } else if (word.startsWith("caps=")) {
                caps = word.substring(5).toLowerCase(Locale.US);
            }
        }
        return version > 1 ? new Announcement(version, caps) : NONE;
    }
}
