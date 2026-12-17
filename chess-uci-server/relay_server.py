"""Chess UCI Relay Server - TCP relay for NAT traversal.

Standalone asyncio TCP server deployable on any VPS. Pairs chess servers
and DroidFish clients that cannot connect directly (strict NAT, firewalls).

Protocol:
  Server role:  SESSION <id> server\n  ->  REGISTERED\n  ... PAIRED\n
  Client role:  SESSION <id> client\n  ->  CONNECTED\n
  After pairing, data is piped bidirectionally until either side disconnects.

  Error replies (connection is closed afterwards):
    ERROR max sessions reached        - session limit hit
    ERROR session already registered  - a live server already owns the session
    ERROR session busy                - session already has a paired client
    ERROR unknown session             - no live server registered
    ERROR invalid protocol / ERROR invalid role

Usage:
  python relay_server.py [--port 19000] [--max-sessions 100]

License: GPL-3.0
"""

import argparse
import asyncio
import ipaddress
import logging
import socket
import time

# Session storage: session_id -> {
#   server_reader, server_writer, registered_at, paired_event,
#   client_reader, client_writer, paired_at, closed_event }
sessions = {}
sessions_lock = asyncio.Lock()

MAX_SESSIONS = 100
# Registration needs no password, so one address must not use up all sessions.
# A server in single-port mode needs one session, otherwise one per engine.
MAX_SESSIONS_PER_ADDRESS = 20
STALE_TIMEOUT = 3600  # 1 hour; applies to unpaired registrations only

# An unpaired registration older than this may be replaced by a new server
# registration even if its TCP connection still looks open.  chess.py
# re-registers every 300 s (RELAY_KEEPALIVE_SEC), so a live, current server
# never holds an unpaired registration this long; anything older is a
# connection whose close never reached us (NAT drop, power loss, ...).
REPLACE_UNPAIRED_AFTER = 600

# TCP keepalive so silently dead peers (NAT mapping dropped, host gone) are
# detected in about KEEPIDLE + KEEPINTVL * KEEPCNT seconds.
TCP_KEEPIDLE = 60
TCP_KEEPINTVL = 15
TCP_KEEPCNT = 4


def _log_id(session_id):
    """Start of a session ID. The whole ID gives access, so it is never logged."""
    return session_id[:6] + "..."


def _address(writer):
    """Address to count sessions by: an IPv6 network usually is one customer."""
    peer = writer.get_extra_info("peername")
    if not peer:
        return None
    try:
        ip = ipaddress.ip_address(peer[0])
    except ValueError:
        return peer[0]
    if ip.version == 6:
        if ip.ipv4_mapped:
            return str(ip.ipv4_mapped)
        return str(ipaddress.ip_network((ip, 64), strict=False))
    return str(ip)


def _enable_keepalive(writer):
    """Enable aggressive TCP keepalive on the connection's socket (best effort)."""
    sock = writer.get_extra_info("socket")
    if sock is None:
        return
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        if hasattr(socket, "TCP_KEEPIDLE"):
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_KEEPIDLE, TCP_KEEPIDLE)
        elif hasattr(socket, "TCP_KEEPALIVE"):  # macOS name for the idle time
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_KEEPALIVE, TCP_KEEPIDLE)
        if hasattr(socket, "TCP_KEEPINTVL"):
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_KEEPINTVL, TCP_KEEPINTVL)
        if hasattr(socket, "TCP_KEEPCNT"):
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_KEEPCNT, TCP_KEEPCNT)
    except (OSError, AttributeError, TypeError, ValueError) as e:
        logging.debug(f"Could not enable TCP keepalive: {e}")


def _close(writer):
    """Close a stream writer if it is still open."""
    if writer is not None and not writer.is_closing():
        writer.close()


def _server_conn_alive(session):
    """Return True if the session's server connection still looks alive.

    Dead means: the writer is closing/closed, the reader has seen EOF, or the
    registration's watcher already noticed the server going away.
    """
    if session.get("server_dead"):
        return False
    w = session.get("server_writer")
    if w is None or w.is_closing():
        return False
    r = session.get("server_reader")
    if isinstance(r, asyncio.StreamReader) and r.at_eof():
        return False
    return True


def _is_paired(session):
    return session.get("client_writer") is not None


def _registration_replaceable(session, now=None):
    """May a new server registration take over this session?

    Only if the existing server is dead, or the registration is unpaired and
    older than REPLACE_UNPAIRED_AFTER (a close we never saw).  A live server
    is never displaced: the session ID is shared with every paired client, so
    allowing replacement would let any client impersonate the server.
    """
    if not _server_conn_alive(session):
        return True
    if _is_paired(session):
        return False
    now = time.time() if now is None else now
    return now - session.get("registered_at", now) > REPLACE_UNPAIRED_AFTER


async def pipe(reader, writer, label=""):
    """Pipe data from reader to writer until EOF or error."""
    try:
        while True:
            data = await reader.read(4096)
            if not data:
                break
            writer.write(data)
            await writer.drain()
    except (ConnectionResetError, BrokenPipeError, asyncio.CancelledError):
        pass
    except Exception as e:
        logging.debug(f"Pipe {label} error: {e}")
    finally:
        _close(writer)


async def relay_pair(session_id, server_reader, server_writer,
                     client_reader, client_writer):
    """Pipe both directions; when either ends, tear down the other as well."""
    tasks = [
        asyncio.ensure_future(pipe(server_reader, client_writer, f"{_log_id(session_id)} s->c")),
        asyncio.ensure_future(pipe(client_reader, server_writer, f"{_log_id(session_id)} c->s")),
    ]
    try:
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
    finally:
        _close(server_writer)
        _close(client_writer)
        for t in tasks:
            if not t.done():
                t.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)


async def _wait_for_pair_or_server_loss(reader, paired_event):
    """Wait until a client pairs or the server connection goes away.

    Returns True if paired, False if the server disconnected (EOF / error) or
    sent data before PAIRED (protocol violation: servers stay silent until
    PAIRED, so any byte here means a broken or foreign peer).
    """
    wait_task = asyncio.ensure_future(paired_event.wait())
    eof_task = asyncio.ensure_future(reader.read(1))
    try:
        await asyncio.wait({wait_task, eof_task},
                           return_when=asyncio.FIRST_COMPLETED)
    finally:
        # Await the cancelled read so the StreamReader has no pending waiter
        # before the data pipe starts reading from it.
        for t in (wait_task, eof_task):
            if not t.done():
                t.cancel()
        await asyncio.gather(wait_task, eof_task, return_exceptions=True)

    if eof_task.done() and not eof_task.cancelled():
        exc = eof_task.exception()
        if exc is None and eof_task.result():
            logging.warning("Relay: server sent data before PAIRED; dropping registration")
        return False
    return True


async def handle_server_role(session_id, reader, writer):
    """Handle a chess server registering with the relay.

    If a session with the same ID already exists, the new registration only
    takes over when the old server connection is dead (or unpaired for longer
    than REPLACE_UNPAIRED_AFTER).  That keeps legitimate reconnects working
    (chess.py closes and re-registers every keepalive period, or after a
    restart) while refusing to let anyone who merely knows the session ID
    displace a live server.  A refused registration gets
    "ERROR session already registered".
    """
    peer = writer.get_extra_info("peername")
    address = _address(writer)
    async with sessions_lock:
        old = sessions.get(session_id)
        if old is not None:
            if not _registration_replaceable(old):
                logging.warning(
                    f"Session {_log_id(session_id)}: rejected server registration from "
                    f"{peer}: a live server already owns this session "
                    f"({'paired' if _is_paired(old) else 'waiting'})")
                writer.write(b"ERROR session already registered\n")
                try:
                    await writer.drain()
                except (ConnectionError, OSError):
                    pass
                writer.close()
                return

            # Server reconnection: close old connections, replace session
            _close(old.get("server_writer"))
            _close(old.get("client_writer"))
            old_event = old.get("paired_event")
            if old_event and not old_event.is_set():
                old_event.set()  # wake old handler so it can exit cleanly
            logging.info(f"Session {_log_id(session_id)}: server reconnected (replaced old)")

        elif len(sessions) >= MAX_SESSIONS:
            writer.write(b"ERROR max sessions reached\n")
            await writer.drain()
            writer.close()
            return

        elif address is not None and MAX_SESSIONS_PER_ADDRESS <= sum(
                s.get("address") == address for s in sessions.values()):
            logging.warning(f"Rejected server registration from {address}: "
                            f"already has {MAX_SESSIONS_PER_ADDRESS} sessions")
            writer.write(b"ERROR max sessions per address reached\n")
            await writer.drain()
            writer.close()
            return

        paired_event = asyncio.Event()
        my_session = {
            "address": address,
            "server_reader": reader,
            "server_writer": writer,
            "registered_at": time.time(),
            "paired_event": paired_event,
            "client_reader": None,
            "client_writer": None,
            "paired_at": None,
            "closed_event": asyncio.Event(),
        }
        sessions[session_id] = my_session

    try:
        writer.write(b"REGISTERED\n")
        await writer.drain()
        logging.info(f"Session {_log_id(session_id)}: server registered")

        # Wait for a client to pair, watching for the server going away
        if not await _wait_for_pair_or_server_loss(reader, paired_event):
            my_session["server_dead"] = True
            logging.info(f"Session {_log_id(session_id)}: server disconnected before pairing")
            return

        # Check if we were superseded by a newer server reconnection
        async with sessions_lock:
            if sessions.get(session_id) is not my_session:
                return
            if not _is_paired(my_session):
                return
            client_reader = my_session["client_reader"]
            client_writer = my_session["client_writer"]

        writer.write(b"PAIRED\n")
        await writer.drain()
        logging.info(f"Session {_log_id(session_id)}: paired, starting data relay")

        await relay_pair(session_id, reader, writer, client_reader, client_writer)
        logging.info(f"Session {_log_id(session_id)}: relay ended")
    finally:
        # Whatever happened, release this registration completely: remove it
        # (unless a newer server already replaced it), close both ends, and
        # let the client handler finish.
        async with sessions_lock:
            if sessions.get(session_id) is my_session:
                sessions.pop(session_id, None)
        _close(writer)
        _close(my_session.get("client_writer"))
        my_session["closed_event"].set()


async def handle_client_role(session_id, reader, writer):
    """Handle a DroidFish client connecting via the relay.

    The server-role handler does the piping; this handler just waits until
    that relay (or the registration) has ended, then returns.
    """
    async with sessions_lock:
        session = sessions.get(session_id)
        if not session or not _server_conn_alive(session):
            writer.write(b"ERROR unknown session\n")
            await writer.drain()
            writer.close()
            return
        if _is_paired(session):
            logging.warning(f"Session {_log_id(session_id)}: rejected client from "
                            f"{writer.get_extra_info('peername')}: already paired")
            writer.write(b"ERROR session busy\n")
            await writer.drain()
            writer.close()
            return

        session["client_reader"] = reader
        session["client_writer"] = writer
        session["paired_at"] = time.time()
        closed_event = session.setdefault("closed_event", asyncio.Event())
        # Signal the server and queue CONNECTED before yielding, so CONNECTED
        # is always the first thing the client receives (ahead of piped data).
        session["paired_event"].set()
        writer.write(b"CONNECTED\n")

    logging.info(f"Session {_log_id(session_id)}: client connected")
    try:
        await writer.drain()
    except (ConnectionError, OSError):
        # The pipe sees the client's EOF/error and tears the session down.
        pass

    await closed_event.wait()


async def handle_connection(reader, writer):
    """Dispatch incoming connection to server or client role."""
    peername = writer.get_extra_info("peername")
    _enable_keepalive(writer)
    try:
        line = await asyncio.wait_for(reader.readline(), timeout=10)
        if not line:
            writer.close()
            return

        text = line.decode().strip()
        parts = text.split()

        if len(parts) != 3 or parts[0] != "SESSION":
            writer.write(b"ERROR invalid protocol\n")
            await writer.drain()
            writer.close()
            return

        session_id = parts[1]
        role = parts[2]

        if role == "server":
            await handle_server_role(session_id, reader, writer)
        elif role == "client":
            await handle_client_role(session_id, reader, writer)
        else:
            writer.write(b"ERROR invalid role\n")
            await writer.drain()
            writer.close()

    except asyncio.TimeoutError:
        logging.warning(f"Connection from {peername}: protocol timeout")
        writer.close()
    except Exception as e:
        logging.error(f"Connection from {peername} error: {e}")
        if not writer.is_closing():
            writer.close()


def _collect_stale(now=None):
    """Return IDs of unpaired registrations older than STALE_TIMEOUT.

    Paired sessions are never stale here: an active relay may legitimately
    run for hours (and sit idle while the user thinks).  Their lifetime is
    governed by the pipe itself, which ends on EOF/error from either side;
    TCP keepalive turns silently dead peers into errors.
    """
    now = time.time() if now is None else now
    return [
        sid for sid, s in sessions.items()
        if not _is_paired(s) and now - s.get("registered_at", now) > STALE_TIMEOUT
    ]


async def cleanup_stale_sessions():
    """Periodically remove unpaired registrations older than STALE_TIMEOUT."""
    while True:
        await asyncio.sleep(300)  # Check every 5 minutes
        async with sessions_lock:
            for sid in _collect_stale():
                session = sessions.pop(sid)
                _close(session.get("server_writer"))
                _close(session.get("client_writer"))
                event = session.get("paired_event")
                if event is not None and not event.is_set():
                    event.set()  # wake the server handler so it exits
                logging.info(f"Session {_log_id(sid)}: cleaned up (stale)")


async def run_server(port, max_sessions, max_per_address=MAX_SESSIONS_PER_ADDRESS):
    """Start the relay server."""
    global MAX_SESSIONS, MAX_SESSIONS_PER_ADDRESS
    MAX_SESSIONS = max_sessions
    MAX_SESSIONS_PER_ADDRESS = max_per_address

    server = await asyncio.start_server(handle_connection, "0.0.0.0", port)
    addr = server.sockets[0].getsockname()
    logging.info(f"Relay server listening on {addr[0]}:{addr[1]} "
                 f"(max {max_sessions} sessions)")

    cleanup_task = asyncio.create_task(cleanup_stale_sessions())

    try:
        async with server:
            await server.serve_forever()
    finally:
        cleanup_task.cancel()


def main():
    parser = argparse.ArgumentParser(description="Chess UCI Relay Server")
    parser.add_argument("--port", type=int, default=19000,
                        help="TCP port to listen on (default: 19000)")
    parser.add_argument("--max-sessions", type=int, default=100,
                        help="Maximum concurrent sessions (default: 100)")
    parser.add_argument("--max-sessions-per-address", type=int,
                        default=MAX_SESSIONS_PER_ADDRESS,
                        help="Maximum sessions registered from one address (default: %(default)s)")
    args = parser.parse_args()

    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s [%(levelname)s] %(message)s",
    )

    asyncio.run(run_server(args.port, args.max_sessions, args.max_sessions_per_address))


if __name__ == "__main__":
    main()
