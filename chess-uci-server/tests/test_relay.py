"""Test suite for relay_server.py.

Tests cover:
- Session pairing flow
- Bidirectional data relay
- Disconnect cleanup
- Max sessions limit
- Stale session cleanup
- Invalid protocol handling
- Duplicate session detection
- Session hijack protection (live server cannot be displaced)
- Stale cleanup never touches paired sessions
- Handler/task teardown (no leaked tasks, busy-session rejection)
- End-to-end flows over real loopback TCP
"""

import asyncio
import contextlib
import time
from unittest.mock import AsyncMock, MagicMock, patch

import pytest

import relay_server


@pytest.fixture(autouse=True)
def reset_sessions():
    """Clear sessions between tests."""
    relay_server.sessions.clear()
    relay_server.MAX_SESSIONS = 100
    yield
    relay_server.sessions.clear()


def dead_reader():
    """A real StreamReader that has seen EOF (peer closed its side)."""
    r = asyncio.StreamReader()
    r.feed_eof()
    return r


def mock_writer(closing=False):
    writer = MagicMock()
    writer.write = MagicMock()
    writer.drain = AsyncMock()
    writer.close = MagicMock()
    writer.is_closing = MagicMock(return_value=closing)
    return writer


def written(writer):
    return b"".join(call.args[0] for call in writer.write.call_args_list)


# ===========================================================================
# Pairing Flow Tests
# ===========================================================================


class TestRelayServer:
    """Tests for relay server session management."""

    @pytest.mark.asyncio
    async def test_server_registration(self):
        """Server role should register and get REGISTERED response."""
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        # Simulate: register, then cancel while waiting for pair
        reader.readline = AsyncMock(side_effect=[
            b"SESSION test123 server\n",
        ])

        # Run handle_connection which dispatches to handle_server_role
        # The server will wait for a paired event; we cancel it
        task = asyncio.create_task(relay_server.handle_connection(reader, writer))
        await asyncio.sleep(0.1)

        # Check REGISTERED was sent
        calls = writer.write.call_args_list
        assert any("REGISTERED" in str(call) for call in calls)

        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass

    @pytest.mark.asyncio
    async def test_client_connection(self):
        """Client should get CONNECTED when session exists."""
        # Pre-register a session
        paired_event = asyncio.Event()
        async with relay_server.sessions_lock:
            relay_server.sessions["test456"] = {
                "server_reader": AsyncMock(),
                "server_writer": MagicMock(is_closing=MagicMock(return_value=False)),
                "registered_at": time.time(),
                "paired_event": paired_event,
                "client_reader": None,
                "client_writer": None,
            }

        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        reader.readline = AsyncMock(return_value=b"SESSION test456 client\n")

        task = asyncio.create_task(relay_server.handle_connection(reader, writer))
        await asyncio.sleep(0.1)

        calls = writer.write.call_args_list
        assert any("CONNECTED" in str(call) for call in calls)
        assert paired_event.is_set()

        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass

    @pytest.mark.asyncio
    async def test_unknown_session(self):
        """Client connecting to unknown session should get ERROR."""
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        reader.readline = AsyncMock(return_value=b"SESSION unknown123 client\n")

        await relay_server.handle_connection(reader, writer)

        calls = writer.write.call_args_list
        assert any("ERROR" in str(call) for call in calls)
        writer.close.assert_called()

    @pytest.mark.asyncio
    async def test_invalid_protocol(self):
        """Invalid first line should get ERROR response."""
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        reader.readline = AsyncMock(return_value=b"INVALID COMMAND\n")

        await relay_server.handle_connection(reader, writer)

        calls = writer.write.call_args_list
        assert any("ERROR" in str(call) for call in calls)

    @pytest.mark.asyncio
    async def test_reconnect_replaces_old(self):
        """Server reconnect should replace a dead old session and send REGISTERED.

        (Adjusted: the old server connection is now dead -- its reader saw EOF.
        Replacing a *live* server is the session-hijack bug; see TestHijack.)
        """
        # Pre-register a session whose server already closed its side
        old_writer = MagicMock()
        old_writer.is_closing = MagicMock(return_value=False)
        old_writer.close = MagicMock()
        paired_event = asyncio.Event()
        async with relay_server.sessions_lock:
            relay_server.sessions["recon123"] = {
                "server_reader": dead_reader(),
                "server_writer": old_writer,
                "registered_at": time.time(),
                "paired_event": paired_event,
                "client_reader": None,
                "client_writer": None,
            }

        new_reader = AsyncMock()
        new_writer = MagicMock()
        new_writer.write = MagicMock()
        new_writer.drain = AsyncMock()
        new_writer.close = MagicMock()
        new_writer.is_closing = MagicMock(return_value=False)

        new_reader.readline = AsyncMock(return_value=b"SESSION recon123 server\n")

        task = asyncio.create_task(relay_server.handle_connection(new_reader, new_writer))
        await asyncio.sleep(0.1)

        # Old writer should be closed
        old_writer.close.assert_called()
        # New writer should get REGISTERED
        calls = new_writer.write.call_args_list
        assert any(b"REGISTERED" in call.args[0] for call in calls)

        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass

    @pytest.mark.asyncio
    async def test_max_sessions(self):
        """Exceeding max sessions should get ERROR."""
        relay_server.MAX_SESSIONS = 0  # Set to 0 for testing

        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        reader.readline = AsyncMock(return_value=b"SESSION new123 server\n")

        await relay_server.handle_connection(reader, writer)

        calls = writer.write.call_args_list
        assert any("ERROR max sessions" in str(call) for call in calls)

    @staticmethod
    async def _register(session_id, address):
        """Register a server and return (task, writer) once it was answered."""
        writer = mock_writer()
        writer.get_extra_info = lambda key: (address, 5000) if key == "peername" else None
        task = asyncio.create_task(relay_server.handle_server_role(
            session_id, asyncio.StreamReader(), writer))
        for _ in range(100):
            if writer.write.called:
                break
            await asyncio.sleep(0.01)
        return task, writer

    @pytest.mark.asyncio
    async def test_one_address_cannot_use_up_all_sessions(self, monkeypatch):
        monkeypatch.setattr(relay_server, "MAX_SESSIONS_PER_ADDRESS", 3)
        results = [await self._register(f"flood{i}", "198.51.100.7") for i in range(5)]
        assert [written(w).split()[0] for _, w in results] == \
            [b"REGISTERED"] * 3 + [b"ERROR"] * 2
        other = await self._register("other", "203.0.113.9")
        assert written(other[1]) == b"REGISTERED\n"
        for task, _ in results + [other]:
            task.cancel()
        await asyncio.gather(*(t for t, _ in results + [other]), return_exceptions=True)
        assert relay_server.sessions == {}
        # A closed session makes room again
        task, writer = await self._register("flood9", "198.51.100.7")
        assert written(writer) == b"REGISTERED\n"
        task.cancel()

    @pytest.mark.parametrize("peer, expected", [
        ("198.51.100.7", "198.51.100.7"), ("::ffff:198.51.100.7", "198.51.100.7"),
        ("2001:db8:1:2:3:4:5:6", "2001:db8:1:2::/64"), (None, None),
    ])
    def test_address(self, peer, expected):
        writer = mock_writer()
        writer.get_extra_info = lambda key: peer and (peer, 1)
        assert relay_server._address(writer) == expected

    @pytest.mark.asyncio
    async def test_session_id_is_not_logged(self, caplog):
        caplog.set_level("DEBUG")
        secret = "0123456789abcdef01234567"
        task, _ = await self._register(secret, "198.51.100.7")
        task.cancel()
        await asyncio.gather(task, return_exceptions=True)
        assert "012345..." in caplog.text and secret not in caplog.text

    @pytest.mark.asyncio
    async def test_stale_cleanup(self):
        """Stale sessions should be cleaned up."""
        # Add a stale session
        async with relay_server.sessions_lock:
            relay_server.sessions["stale123"] = {
                "server_reader": AsyncMock(),
                "server_writer": MagicMock(is_closing=MagicMock(return_value=False),
                                           close=MagicMock()),
                "registered_at": time.time() - 7200,  # 2 hours ago
                "paired_event": asyncio.Event(),
                "client_reader": None,
                "client_writer": None,
            }

        # Run cleanup once (patch sleep to avoid waiting)
        with patch("asyncio.sleep", side_effect=[None, asyncio.CancelledError()]):
            try:
                await relay_server.cleanup_stale_sessions()
            except asyncio.CancelledError:
                pass

        assert "stale123" not in relay_server.sessions

    @pytest.mark.asyncio
    async def test_bidirectional_pipe(self):
        """Data should flow in both directions through pipe."""
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        # Simulate reading two chunks then EOF
        reader.read = AsyncMock(side_effect=[b"data1", b"data2", b""])

        await relay_server.pipe(reader, writer, "test")

        assert writer.write.call_count == 2
        writer.write.assert_any_call(b"data1")
        writer.write.assert_any_call(b"data2")

    @pytest.mark.asyncio
    async def test_pipe_handles_disconnect(self):
        """Pipe should handle disconnection gracefully."""
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        reader.read = AsyncMock(side_effect=ConnectionResetError())

        # Should not raise
        await relay_server.pipe(reader, writer, "test")


# ===========================================================================
# Server Reconnection Tests
# ===========================================================================


class TestServerReconnect:
    """Tests for relay server reconnection support."""

    @pytest.mark.asyncio
    async def test_reconnect_closes_old_client(self):
        """Reconnecting server should also close a paired client.

        (Adjusted: the old server connection is dead -- reader at EOF.)
        """
        old_server_writer = MagicMock()
        old_server_writer.is_closing = MagicMock(return_value=False)
        old_server_writer.close = MagicMock()
        old_client_writer = MagicMock()
        old_client_writer.is_closing = MagicMock(return_value=False)
        old_client_writer.close = MagicMock()
        paired_event = asyncio.Event()
        paired_event.set()  # Already paired

        async with relay_server.sessions_lock:
            relay_server.sessions["paired789"] = {
                "server_reader": dead_reader(),
                "server_writer": old_server_writer,
                "registered_at": time.time(),
                "paired_event": paired_event,
                "client_reader": AsyncMock(),
                "client_writer": old_client_writer,
            }

        new_reader = AsyncMock()
        new_writer = MagicMock()
        new_writer.write = MagicMock()
        new_writer.drain = AsyncMock()
        new_writer.close = MagicMock()
        new_writer.is_closing = MagicMock(return_value=False)

        # Simulate new server registering with same session ID
        task = asyncio.create_task(
            relay_server.handle_server_role("paired789", new_reader, new_writer)
        )
        await asyncio.sleep(0.1)

        # Both old connections should be closed
        old_server_writer.close.assert_called()
        old_client_writer.close.assert_called()
        # New server gets REGISTERED
        calls = new_writer.write.call_args_list
        assert any(b"REGISTERED" in call.args[0] for call in calls)

        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass

    @pytest.mark.asyncio
    async def test_superseded_handler_exits(self):
        """Old handler should exit cleanly when superseded by reconnection.

        (Adjusted: supersession now only happens when the old registration is
        replaceable -- here an unpaired registration older than
        REPLACE_UNPAIRED_AFTER whose close never reached the relay.)
        """
        # Start first server handler (open connection, no data)
        reader1 = asyncio.StreamReader()
        writer1 = mock_writer()

        task1 = asyncio.create_task(
            relay_server.handle_server_role("super123", reader1, writer1)
        )
        await asyncio.sleep(0.1)

        # Verify session is registered, then age it past the replace threshold
        assert "super123" in relay_server.sessions
        relay_server.sessions["super123"]["registered_at"] -= (
            relay_server.REPLACE_UNPAIRED_AFTER + 10)

        # Reconnect with new server (same session ID)
        reader2 = asyncio.StreamReader()
        writer2 = mock_writer()

        task2 = asyncio.create_task(
            relay_server.handle_server_role("super123", reader2, writer2)
        )
        await asyncio.sleep(0.1)

        # Old handler (task1) should have exited (writer1 closed)
        writer1.close.assert_called()
        assert task1.done()
        # The new registration owns the session
        assert relay_server.sessions["super123"]["server_writer"] is writer2

        # New handler is now waiting for client
        calls2 = writer2.write.call_args_list
        assert any(b"REGISTERED" in call.args[0] for call in calls2)

        task2.cancel()
        try:
            await task2
        except asyncio.CancelledError:
            pass

    @pytest.mark.asyncio
    async def test_reconnect_max_sessions_bypass(self):
        """Reconnection should work even at max sessions (not counted as new).

        (Adjusted: the old server connection is dead -- reader at EOF.)
        """
        relay_server.MAX_SESSIONS = 1

        # Register one session
        paired_event = asyncio.Event()
        async with relay_server.sessions_lock:
            relay_server.sessions["maxtest"] = {
                "server_reader": dead_reader(),
                "server_writer": MagicMock(is_closing=MagicMock(return_value=False),
                                           close=MagicMock()),
                "registered_at": time.time(),
                "paired_event": paired_event,
                "client_reader": None,
                "client_writer": None,
            }

        # Reconnect should still work (replaces, doesn't add)
        reader = AsyncMock()
        writer = MagicMock()
        writer.write = MagicMock()
        writer.drain = AsyncMock()
        writer.close = MagicMock()
        writer.is_closing = MagicMock(return_value=False)

        task = asyncio.create_task(
            relay_server.handle_server_role("maxtest", reader, writer)
        )
        await asyncio.sleep(0.1)

        calls = writer.write.call_args_list
        assert any(b"REGISTERED" in call.args[0] for call in calls)
        # Should NOT get "ERROR max sessions"
        assert not any(b"ERROR" in call.args[0] for call in calls)

        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass


# ===========================================================================
# Real-TCP helpers
# ===========================================================================


@contextlib.asynccontextmanager
async def relay_on_loopback():
    """Run the relay's connection handler on an ephemeral loopback port."""
    server = await asyncio.start_server(relay_server.handle_connection,
                                        "127.0.0.1", 0)
    port = server.sockets[0].getsockname()[1]
    try:
        yield port
    finally:
        server.close()
        # 3.12+ waits for open connections; leaked handlers would hang here
        with contextlib.suppress(asyncio.TimeoutError):
            await asyncio.wait_for(server.wait_closed(), timeout=2)


async def open_role(port, session_id, role):
    """Connect, send the SESSION line, return (reader, writer, first reply)."""
    reader, writer = await asyncio.open_connection("127.0.0.1", port)
    writer.write(f"SESSION {session_id} {role}\n".encode())
    await writer.drain()
    reply = await asyncio.wait_for(reader.readline(), timeout=2)
    return reader, writer, reply


async def close_writer(writer):
    writer.close()
    with contextlib.suppress(Exception):
        await writer.wait_closed()


def relay_tasks():
    """Tasks currently running relay connection handlers."""
    return [t for t in asyncio.all_tasks()
            if not t.done() and getattr(t.get_coro(), "__qualname__", "")
            == "handle_connection"]


async def finishes(aw, timeout=1.0):
    """True if the coroutine/task completes within timeout.

    Unlike asyncio.wait_for, this does not cancel it on timeout -- the old
    handlers swallowed CancelledError, which made wait_for look successful.
    """
    task = asyncio.ensure_future(aw)
    done, _ = await asyncio.wait({task}, timeout=timeout)
    if task not in done:
        task.cancel()
        with contextlib.suppress(BaseException):
            await task
        return False
    with contextlib.suppress(Exception):
        task.result()
    return True


async def wait_until(predicate, timeout=2.0):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if predicate():
            return True
        await asyncio.sleep(0.01)
    return predicate()


# ===========================================================================
# Bug 1: Session hijack protection
# ===========================================================================


class TestHijackProtection:
    """A live server registration must not be replaceable by a second one."""

    @pytest.mark.asyncio
    async def test_live_waiting_server_not_replaced(self):
        reader1 = asyncio.StreamReader()  # open, silent: a live waiting server
        writer1 = mock_writer()
        task1 = asyncio.create_task(
            relay_server.handle_server_role("hij1", reader1, writer1))
        await asyncio.sleep(0.05)

        reader2 = asyncio.StreamReader()
        writer2 = mock_writer()
        await relay_server.handle_server_role("hij1", reader2, writer2)

        assert written(writer2).startswith(b"ERROR")
        assert b"REGISTERED" not in written(writer2)
        writer2.close.assert_called()
        # Original server untouched and still owns the session
        writer1.close.assert_not_called()
        assert relay_server.sessions["hij1"]["server_writer"] is writer1
        assert not task1.done()

        task1.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task1

    @pytest.mark.asyncio
    async def test_live_paired_server_not_replaced(self):
        server_writer = mock_writer()
        client_writer = mock_writer()
        event = asyncio.Event()
        event.set()
        relay_server.sessions["hij2"] = {
            "server_reader": asyncio.StreamReader(),
            "server_writer": server_writer,
            "registered_at": time.time() - 7200,  # old, but paired and live
            "paired_event": event,
            "client_reader": asyncio.StreamReader(),
            "client_writer": client_writer,
        }
        writer2 = mock_writer()
        await relay_server.handle_server_role("hij2", asyncio.StreamReader(), writer2)

        assert written(writer2) == b"ERROR session already registered\n"
        server_writer.close.assert_not_called()
        client_writer.close.assert_not_called()
        assert relay_server.sessions["hij2"]["server_writer"] is server_writer

    @pytest.mark.asyncio
    async def test_closing_server_is_replaceable(self):
        """A registration whose writer is already closing is dead -> replace."""
        relay_server.sessions["hij3"] = {
            "server_reader": asyncio.StreamReader(),
            "server_writer": mock_writer(closing=True),
            "registered_at": time.time(),
            "paired_event": asyncio.Event(),
            "client_reader": None,
            "client_writer": None,
        }
        writer2 = mock_writer()
        task = asyncio.create_task(
            relay_server.handle_server_role("hij3", asyncio.StreamReader(), writer2))
        await asyncio.sleep(0.05)
        assert written(writer2) == b"REGISTERED\n"
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task

    async def test_replaceable_rules(self):
        # async: asyncio.StreamReader() needs a running loop on Python 3.12+
        now = time.time()
        live = {"server_reader": asyncio.StreamReader(),
                "server_writer": mock_writer(), "registered_at": now,
                "client_writer": None}
        assert not relay_server._registration_replaceable(live, now)
        # Unpaired and older than the threshold: close was never seen
        aged = dict(live, registered_at=now - relay_server.REPLACE_UNPAIRED_AFTER - 1)
        assert relay_server._registration_replaceable(aged, now)
        # Paired + live is never replaceable, regardless of age
        assert not relay_server._registration_replaceable(
            dict(aged, client_writer=mock_writer()), now)
        # Dead (EOF seen) is always replaceable
        assert relay_server._registration_replaceable(
            dict(live, server_reader=dead_reader()), now)

    @pytest.mark.asyncio
    async def test_hijack_rejected_over_tcp(self):
        async with relay_on_loopback() as port:
            r1, w1, reply1 = await open_role(port, "tcphij", "server")
            assert reply1 == b"REGISTERED\n"
            r2, w2, reply2 = await open_role(port, "tcphij", "server")
            assert reply2.startswith(b"ERROR")
            assert await asyncio.wait_for(r2.read(), timeout=2) == b""  # closed

            # The real server still gets the client
            rc, wc, replyc = await open_role(port, "tcphij", "client")
            assert replyc == b"CONNECTED\n"
            assert await asyncio.wait_for(r1.readline(), timeout=2) == b"PAIRED\n"
            for w in (w1, w2, wc):
                await close_writer(w)

    @pytest.mark.asyncio
    async def test_legit_reconnect_after_close_over_tcp(self):
        """chess.py keepalive: close, re-register immediately -> REGISTERED."""
        async with relay_on_loopback() as port:
            r1, w1, reply1 = await open_role(port, "tcprecon", "server")
            assert reply1 == b"REGISTERED\n"
            await close_writer(w1)
            # Relay notices the close and drops the registration
            assert await wait_until(lambda: "tcprecon" not in relay_server.sessions)
            r2, w2, reply2 = await open_role(port, "tcprecon", "server")
            assert reply2 == b"REGISTERED\n"
            await close_writer(w2)

    @pytest.mark.asyncio
    async def test_legit_reconnect_eof_race(self):
        """EOF already buffered but watcher not yet run: still replaceable."""
        reader1 = asyncio.StreamReader()
        writer1 = mock_writer()
        task1 = asyncio.create_task(
            relay_server.handle_server_role("race1", reader1, writer1))
        await asyncio.sleep(0.05)
        reader1.feed_eof()  # FIN arrives; no yield before the re-registration
        writer2 = mock_writer()
        task2 = asyncio.create_task(
            relay_server.handle_server_role("race1", asyncio.StreamReader(), writer2))
        await asyncio.sleep(0.05)
        assert written(writer2) == b"REGISTERED\n"
        assert task1.done()
        assert relay_server.sessions["race1"]["server_writer"] is writer2
        task2.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task2


# ===========================================================================
# Bug 2: Stale cleanup must not cut paired sessions
# ===========================================================================


class TestStaleCleanup:

    @pytest.mark.asyncio
    async def test_paired_session_survives_cleanup(self):
        server_writer = mock_writer()
        client_writer = mock_writer()
        event = asyncio.Event()
        event.set()
        relay_server.sessions["active1"] = {
            "server_reader": asyncio.StreamReader(),
            "server_writer": server_writer,
            "registered_at": time.time() - 7200,  # registered 2 h ago
            "paired_event": event,
            "client_reader": asyncio.StreamReader(),
            "client_writer": client_writer,
        }
        with patch("asyncio.sleep", side_effect=[None, asyncio.CancelledError()]):
            with contextlib.suppress(asyncio.CancelledError):
                await relay_server.cleanup_stale_sessions()

        assert "active1" in relay_server.sessions
        server_writer.close.assert_not_called()
        client_writer.close.assert_not_called()

    @pytest.mark.asyncio
    async def test_stale_unpaired_cleanup_wakes_handler(self):
        """Cleaning an unpaired registration ends its server handler too."""
        reader = asyncio.StreamReader()
        writer = mock_writer()
        task = asyncio.create_task(
            relay_server.handle_server_role("stale2", reader, writer))
        await asyncio.sleep(0.05)
        relay_server.sessions["stale2"]["registered_at"] -= 7200

        with patch("asyncio.sleep", side_effect=[None, asyncio.CancelledError()]):
            with contextlib.suppress(asyncio.CancelledError):
                await relay_server.cleanup_stale_sessions()

        assert "stale2" not in relay_server.sessions
        writer.close.assert_called()
        assert await finishes(task)

    def test_collect_stale_selects_only_unpaired(self):
        now = time.time()
        old = now - relay_server.STALE_TIMEOUT - 1
        relay_server.sessions.update({
            "old_unpaired": {"registered_at": old, "client_writer": None},
            "old_paired": {"registered_at": old, "client_writer": mock_writer()},
            "new_unpaired": {"registered_at": now, "client_writer": None},
        })
        assert relay_server._collect_stale(now) == ["old_unpaired"]


# ===========================================================================
# Bugs 3 + 4: task leaks, busy sessions, full teardown
# ===========================================================================


class TestTeardown:

    @pytest.mark.asyncio
    async def test_second_client_rejected_on_paired_session(self):
        client_writer = mock_writer()
        event = asyncio.Event()
        event.set()
        relay_server.sessions["busy1"] = {
            "server_reader": asyncio.StreamReader(),
            "server_writer": mock_writer(),
            "registered_at": time.time(),
            "paired_event": event,
            "client_reader": asyncio.StreamReader(),
            "client_writer": client_writer,
        }
        writer2 = mock_writer()
        # Must return promptly instead of hanging forever
        assert await finishes(
            relay_server.handle_client_role("busy1", asyncio.StreamReader(), writer2))
        assert written(writer2) == b"ERROR session busy\n"
        writer2.close.assert_called()
        assert relay_server.sessions["busy1"]["client_writer"] is client_writer

    @pytest.mark.asyncio
    async def test_client_on_dead_registration_rejected(self):
        relay_server.sessions["dead1"] = {
            "server_reader": dead_reader(),
            "server_writer": mock_writer(),
            "registered_at": time.time(),
            "paired_event": asyncio.Event(),
            "client_reader": None,
            "client_writer": None,
        }
        writer = mock_writer()
        assert await finishes(
            relay_server.handle_client_role("dead1", asyncio.StreamReader(), writer))
        assert written(writer) == b"ERROR unknown session\n"

    @pytest.mark.asyncio
    async def test_paired_write_failure_releases_session(self):
        """If PAIRED can't be delivered, client is closed and session removed."""
        server_reader = asyncio.StreamReader()
        server_writer = mock_writer()
        server_writer.drain = AsyncMock(side_effect=[None, ConnectionResetError()])
        server_task = asyncio.create_task(
            relay_server.handle_server_role("pfail", server_reader, server_writer))
        await asyncio.sleep(0.05)

        client_writer = mock_writer()
        client_task = asyncio.create_task(
            relay_server.handle_client_role("pfail", asyncio.StreamReader(),
                                            client_writer))
        assert await finishes(server_task)
        assert await finishes(client_task)  # no leaked waiter
        client_writer.close.assert_called()
        assert "pfail" not in relay_server.sessions

    @pytest.mark.asyncio
    async def test_relay_data_and_client_disconnect_over_tcp(self):
        async with relay_on_loopback() as port:
            rs, ws, reply = await open_role(port, "e2e1", "server")
            assert reply == b"REGISTERED\n"
            rc, wc, reply = await open_role(port, "e2e1", "client")
            assert reply == b"CONNECTED\n"
            assert await asyncio.wait_for(rs.readline(), timeout=2) == b"PAIRED\n"

            ws.write(b"AUTH_REQUIRED\n")
            await ws.drain()
            assert await asyncio.wait_for(rc.readline(), timeout=2) == b"AUTH_REQUIRED\n"
            wc.write(b"uci\n")
            await wc.drain()
            assert await asyncio.wait_for(rs.readline(), timeout=2) == b"uci\n"

            # A second client while paired is rejected, not left hanging
            r3, w3, reply3 = await open_role(port, "e2e1", "client")
            assert reply3 == b"ERROR session busy\n"
            assert await asyncio.wait_for(r3.read(), timeout=2) == b""
            await close_writer(w3)

            # Client disconnects -> server side sees EOF, everything released
            await close_writer(wc)
            assert await asyncio.wait_for(rs.read(), timeout=2) == b""
            await close_writer(ws)
            assert await wait_until(lambda: not relay_server.sessions)
            assert await wait_until(lambda: not relay_tasks())

    @pytest.mark.asyncio
    async def test_server_disconnect_closes_client_over_tcp(self):
        async with relay_on_loopback() as port:
            rs, ws, _ = await open_role(port, "e2e2", "server")
            rc, wc, reply = await open_role(port, "e2e2", "client")
            assert reply == b"CONNECTED\n"
            assert await asyncio.wait_for(rs.readline(), timeout=2) == b"PAIRED\n"

            await close_writer(ws)
            assert await asyncio.wait_for(rc.read(), timeout=2) == b""
            await close_writer(wc)
            assert await wait_until(lambda: not relay_server.sessions)
            assert await wait_until(lambda: not relay_tasks())

            # Server can register the same session again right away
            rs2, ws2, reply2 = await open_role(port, "e2e2", "server")
            assert reply2 == b"REGISTERED\n"
            await close_writer(ws2)

    @pytest.mark.asyncio
    async def test_unpaired_server_disconnect_releases_task_over_tcp(self):
        async with relay_on_loopback() as port:
            rs, ws, _ = await open_role(port, "e2e3", "server")
            assert await wait_until(lambda: len(relay_tasks()) == 1)
            await close_writer(ws)
            assert await wait_until(lambda: not relay_server.sessions)
            assert await wait_until(lambda: not relay_tasks())
            # Client now gets a clean error instead of a dead pairing
            rc, wc, reply = await open_role(port, "e2e3", "client")
            assert reply == b"ERROR unknown session\n"
            await close_writer(wc)

    @pytest.mark.asyncio
    async def test_server_data_before_paired_drops_registration(self):
        async with relay_on_loopback() as port:
            rs, ws, _ = await open_role(port, "e2e4", "server")
            ws.write(b"junk\n")
            await ws.drain()
            assert await asyncio.wait_for(rs.read(), timeout=2) == b""
            assert await wait_until(lambda: not relay_server.sessions)
            await close_writer(ws)
