"""Pairing by a code typed into the app: the key exchange and what the server
gives away to whom. The run against a real server is in test_setup.py."""
import asyncio
import hashlib
import json
import os
import time

import pytest

import chess

FINGERPRINT = "ab" * 32
PAYLOAD = '{"type":"chess-uci-server","token":"secret"}'
# The same exchange as in the app's CodePairingTest: both must give these proofs
VECTOR = {"code": "482913", "client_exponent": 0x1234567890ABCDEF1234567890ABCDEF,
          "server_exponent": 0xFEDCBA0987654321FEDCBA0987654321,
          "server_proof": "1c0233821dcc8378668f9f19ea2970facd8c3984a4a898f56362534e84e772fe",
          "client_proof": "f26cdac4e03d1f179d225a7e340db397bbe85be06bb295dbe0e5c7157047680a"}


class App:
    """The app's side of a connection, with what the server wrote."""

    def __init__(self, code, address="192.168.1.50", tls=True, lines=None):
        self.secret = chess.pairing_secret(code)
        self.exponent = 12345678901234567890
        self.message = chess.pairing_message(self.secret, self.exponent, chess.PAIRING_M)
        self.written = []
        self.address, self.tls, self.lines = address, tls, lines

    def get_extra_info(self, name):
        return {"peername": (self.address, 5), "sockname": ("192.168.1.2", 9998),
                "ssl_object": object() if self.tls else None}.get(name)

    def write(self, data):
        self.written += data.decode().split()

    async def drain(self):
        pass

    async def readline(self):
        """The confirmation, as the app sends it after the server's answer."""
        if self.lines is not None:
            return self.lines.pop(0)
        _, server_message, server_proof = self.written[-3:]
        shared = chess.pairing_shared(self.secret, self.exponent, int(server_message, 16),
                                      chess.PAIRING_N)
        expected, proof = chess.pairing_proofs(
            self.secret, self.message, int(server_message, 16), shared, FINGERPRINT)
        self.server_proven = server_proof == expected
        return f"PAIR_CONFIRM {proof}\n".encode()

    async def pair(self, config):
        await chess.pair_by_code(self, self, config, f"{self.message:x}")
        return self.written


@pytest.fixture
def config(tmp_path, monkeypatch):
    monkeypatch.setattr(chess, "tls_is_usable", lambda cfg: True)
    monkeypatch.setattr(chess, "get_cert_fingerprint", lambda path: "AB:" * 31 + "AB")
    monkeypatch.setattr(chess, "client_events", [])
    return {"auth_token": "secret", "enable_tls": True,
            "pid_file": str(tmp_path / "server.pid")}


def state(config):
    return json.loads(open(chess.pairing_path(config)).read())


def test_group_and_its_hidden_elements():
    assert hashlib.sha256(f"{chess.PAIRING_P:x}".encode()).hexdigest().startswith("e71e1291")
    for element in (chess.PAIRING_G, chess.PAIRING_M, chess.PAIRING_N):
        assert 1 < element < chess.PAIRING_P - 1
        assert pow(element, chess.PAIRING_Q, chess.PAIRING_P) == 1
    assert chess.PAIRING_M != chess.PAIRING_N


def test_both_sides_get_the_proofs_of_the_app_test():
    secret = chess.pairing_secret(VECTOR["code"])
    client = chess.pairing_message(secret, VECTOR["client_exponent"], chess.PAIRING_M)
    server = chess.pairing_message(secret, VECTOR["server_exponent"], chess.PAIRING_N)
    for_server = chess.pairing_shared(secret, VECTOR["server_exponent"], client, chess.PAIRING_M)
    for_client = chess.pairing_shared(secret, VECTOR["client_exponent"], server, chess.PAIRING_N)
    assert for_server == for_client
    assert chess.pairing_proofs(secret, client, server, for_server, FINGERPRINT) == (
        VECTOR["server_proof"], VECTOR["client_proof"])


def test_messages_outside_the_group_are_refused():
    secret = chess.pairing_secret("482913")
    for bad in (0, 1, chess.PAIRING_P - 1, chess.PAIRING_P, chess.PAIRING_P + 2, chess.PAIRING_P - 2):
        # 3 is not a square, so not in the group of the squares
        assert chess.pairing_shared(secret, 5, bad, chess.PAIRING_M) is None


def test_a_code_is_new_each_time_and_needs_encryption_and_a_login(config, monkeypatch):
    codes = {chess.open_pairing_code(config, PAYLOAD) for _ in range(20)}
    assert len(codes) > 15 and all(len(c) == 6 and c.isdigit() for c in codes)
    assert state(config)["tries"] == chess.PAIRING_TRIES
    assert chess.open_pairing_code(config | {"auth_token": ""}, PAYLOAD) == ""
    monkeypatch.setattr(chess, "tls_is_usable", lambda cfg: False)
    assert chess.open_pairing_code(config, PAYLOAD) == ""


@pytest.mark.asyncio
async def test_the_right_code_gets_the_pairing_data_once(config):
    code = chess.open_pairing_code(config, PAYLOAD)
    app = App(code)
    written = await app.pair(config)
    assert written[0] == "PAIR_REPLY" and app.server_proven
    assert written[3] == "PAIR_OK" and bytes.fromhex(written[4]).decode() == PAYLOAD
    assert chess.client_events[-1]["result"] == "paired with the code"
    assert await App(code).pair(config) == ["PAIR_CLOSED"]


@pytest.mark.asyncio
async def test_a_wrong_code_gets_nothing_and_uses_up_the_tries(config):
    code = chess.open_pairing_code(config, PAYLOAD)
    wrong = "000000" if code != "000000" else "111111"
    for left in range(chess.PAIRING_TRIES - 1, -1, -1):
        app = App(wrong)
        written = await app.pair(config)
        assert written[0] == "PAIR_REPLY" and written[3:] == ["PAIR_FAILED"]
        assert not app.server_proven and PAYLOAD.encode().hex() not in written
        assert state(config)["tries"] == left
    assert "used up" in chess.client_events[-1]["result"]
    assert await App(code).pair(config) == ["PAIR_CLOSED"]   # Even the right one
    assert not os.path.exists(chess.pairing_path(config))    # It held the access token


@pytest.mark.asyncio
async def test_an_app_that_leaves_after_the_answer_has_used_a_try(config):
    chess.open_pairing_code(config, PAYLOAD)
    for lines in ([b""], [asyncio.TimeoutError]):
        app = App("000000", lines=lines)
        if lines == [asyncio.TimeoutError]:
            async def never():
                raise asyncio.TimeoutError
            app.readline = never
        assert (await app.pair(config))[0] == "PAIR_REPLY"
    assert state(config)["tries"] == chess.PAIRING_TRIES - 2


@pytest.mark.asyncio
async def test_no_pairing_without_encryption_from_the_internet_or_after_the_time(config):
    code = chess.open_pairing_code(config, PAYLOAD)
    assert await App(code, tls=False).pair(config) == ["PAIR_CLOSED"]
    assert await App(code, address="8.8.8.8").pair(config) == ["PAIR_CLOSED"]
    assert state(config)["tries"] == chess.PAIRING_TRIES    # They did not get to guess
    assert (await App(code, address="8.8.8.8").pair(config | {"_via_relay": True}))[3] == "PAIR_OK"

    code = chess.open_pairing_code(config, PAYLOAD)
    pairing = state(config) | {"expires": time.time() - 1}
    chess.write_private_json(pairing, chess.pairing_path(config))
    assert await App(code).pair(config) == ["PAIR_CLOSED"]
    assert not os.path.exists(chess.pairing_path(config))


@pytest.mark.asyncio
async def test_bad_messages_are_refused(config):
    chess.open_pairing_code(config, PAYLOAD)
    for message in ("zz", "1", f"{chess.PAIRING_P:x}", ""):
        app = App("000000")
        await chess.pair_by_code(app, app, config, message)
        assert app.written == ["PAIR_FAILED"]


@pytest.mark.asyncio
async def test_pairing_is_not_a_failed_login(config):
    code = chess.open_pairing_code(config, PAYLOAD)
    app = App(code)
    first = [f"PAIR {app.message:x}\n".encode()]
    confirm = app.readline

    async def readline():
        return first.pop() if first else await confirm()
    app.readline = readline
    written = app.written
    assert await chess.authenticate_client_multi(app, app, config) is None
    assert written[0] == "AUTH_REQUIRED" and "AUTH_FAIL" not in written
    assert "PAIR_OK" in written


def test_addresses_to_type_name_the_port_only_if_it_is_unusual():
    assert chess.pairing_addresses({"host": "192.168.1.20", "port": 9998,
                                    "tailscale_host": "100.64.0.9"}) == ["192.168.1.20", "100.64.0.9"]
    assert chess.pairing_addresses({"host": "100.64.0.9", "tailscale_host": "100.64.0.9",
                                    "engines": [{"port": 9999}]}) == ["100.64.0.9:9999"]
