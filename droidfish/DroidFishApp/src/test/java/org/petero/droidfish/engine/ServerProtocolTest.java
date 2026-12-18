package org.petero.droidfish.engine;

import org.junit.Test;

import static org.junit.Assert.*;

public class ServerProtocolTest {
    @Test
    public void announcementAtTheEndOfTheLoginLine() {
        ServerProtocol.Announcement a =
                ServerProtocol.parse("AUTH_REQUIRED token,psk protocol=2 caps=ping,limits");
        assertEquals(2, a.version);
        assertTrue(a.has("ping"));
        assertTrue(a.has("limits"));
        assertFalse(a.has("pin"));
        assertFalse(a.has(""));
    }

    @Test
    public void announcementInTheEngineList() {
        ServerProtocol.Announcement a = ServerProtocol.parse("SERVER protocol=3 caps=PING");
        assertEquals(3, a.version);
        assertTrue("capabilities ignore case", a.has(ServerProtocol.CAN_PING));
        assertFalse(a.has("limits"));
    }

    @Test
    public void olderServerAnnouncesNothing() {
        for (String line : new String[]{"AUTH_REQUIRED", "AUTH_REQUIRED token,psk", "AUTH_REQUIRED psk",
                                        "", null, "SERVER", "SERVER caps=ping",
                                        "AUTH_REQUIRED protocol=two caps=ping",
                                        "AUTH_REQUIRED protocol=1 caps=ping",
                                        "AUTH_REQUIRED protocol= caps=ping"}) {
            ServerProtocol.Announcement a = ServerProtocol.parse(line);
            assertEquals(String.valueOf(line), 1, a.version);
            assertFalse(String.valueOf(line), a.has("ping"));
        }
    }

    @Test
    public void wordsMayComeInAnyOrderAndWithUnknownOnes() {
        ServerProtocol.Announcement a =
                ServerProtocol.parse("  SERVER  name=x caps=limits,ping,new  protocol=2  later=1 ");
        assertEquals(2, a.version);
        assertTrue(a.has("ping"));
        assertTrue(a.has("new"));
    }
}
