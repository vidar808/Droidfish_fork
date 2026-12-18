"""The window that manages the server. Its widgets are tested on a virtual
screen with the results of commands made up; what the commands do is tested
in test_setup.py."""
import gc
import os
import shutil
import subprocess
import sys
import time

import pytest

tk = pytest.importorskip("tkinter", reason="needs Tkinter (python3-tk)")

import chess
import server_setup
import server_window


def check(name, status="ok", message="works", **more):
    return dict(name=name, status=status, message=message, **more)


def status(*checks, ok=True, running=True, **more):
    return dict(ok=ok, running=running, pid=7 if running else None, connect="lan",
                engines=["Stockfish"], checks=list(checks) or [check("Access", message="You")],
                **more)


STOPPED = status(check("Server", "fail", "not running"), ok=False, running=False)


# --- What to say -----------------------------------------------------------------


@pytest.mark.parametrize("result, level, words", [
    (status(), "ok", "Ready"),
    (STOPPED, "info", "stopped"),
    (status(check("Firewall", "warn", "blocks")), "warn", "something to check"),
    (status(check("Access"), check("Last client", "warn", "refused")), "ok", "Ready"),
    (status(check("Network", "warn"), check("Server", "fail", "broken"), ok=False),
     "fail", "cannot connect"),
    ({"ok": False, "error": "Invalid JSON"}, "fail", "settings"),
])
def test_summary(result, level, words):
    found, headline, explanation = server_window.summarize(result)
    assert found == level and words in headline and explanation


def test_summary_names_the_worst_problem():
    result = status(check("Network", "warn", "meh"), check("Server", "fail", "broken"), ok=False)
    assert server_window.summarize(result)[2] == "Server: broken"


def test_client_text():
    event = {"ip": "192.168.1.7", "engine": "Stockfish", "result": "connected",
             "time": time.time() - 120}
    assert server_window.client_text(event) == \
        ("ok", "192.168.1.7 connected to Stockfish (2 min ago)")
    level, text = server_window.client_text(dict(event, result="wrong or missing token"))
    assert level == "warn" and "scan the QR code again" in text
    assert server_window.client_text(None)[0] == "info"


def test_fixes_that_need_a_password_prompt_have_no_button():
    assert not server_window.can_run({"label": "Allow", "program": ["sudo", "ufw"]})
    assert server_window.can_run({"label": "Start", "commands": [["up"]]})
    assert not server_window.can_run(None)


# --- Commands --------------------------------------------------------------------


class Commands:
    """Stands in for run_command() and remembers what was run."""

    def __init__(self, **results):
        self.results, self.run = results, []

    def __call__(self, arguments, progress=None):
        self.run.append(arguments)
        result = self.results.get(arguments[0].replace("-", "_"), {"ok": True})
        return result(arguments) if callable(result) else result


def test_result_of_a_command_is_followed_by_a_test_and_the_code():
    commands = Commands(doctor=status(), pair={"ok": True, "code": "secret"})
    assert server_window.perform([["remove-engine", "X"]], command=commands) == \
        (status(), "secret", "")
    assert commands.run == [["remove-engine", "X"], ["doctor"], ["pair", "--code"]]


def test_failure_ends_the_work_but_the_state_is_still_shown():
    commands = Commands(add_engine={"ok": False, "error": "no engine"}, doctor=STOPPED)
    result, code, error = server_window.perform([["add-engine", "x"], ["up"]], command=commands)
    assert (result, code, error) == (STOPPED, "", "no engine")
    assert ["up"] not in commands.run


def test_commands_run_the_real_program(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    (tmp_path / "chess.py").symlink_to(chess.__file__)
    monkeypatch.setattr(chess, "program_path", lambda: str(tmp_path / "chess.py"))
    lines = []
    result = server_window.run_command(["doctor"], lines.append)
    assert not result["ok"] and "not set up" in result["error"] and lines
    assert "invalid choice" in server_window.run_command(["nonsense"])["error"]


def test_programs_and_the_tailscale_sign_in(monkeypatch):
    opened = []
    monkeypatch.setattr(server_window.webbrowser, "open", opened.append)
    script = "print('To sign in, visit:\\n\\n\\thttps://login.tailscale.com/a/123\\n')"
    assert server_window.run_program([sys.executable, "-c", script])["ok"]
    assert opened == ["https://login.tailscale.com/a/123"]
    assert "boom" in server_window.run_program([sys.executable, "-c", "exit('boom')"])["error"]
    assert server_window.run_program(["/no/such/program"])["error"]


# --- The window --------------------------------------------------------------------


def start_xvfb(*options):
    """Start a virtual screen. Return its process and display number, or (None, "")
    if it does not come up."""
    read, write = os.pipe()
    process = subprocess.Popen(["Xvfb", "-displayfd", str(write), "-screen", "0", "1200x900x24",
                                *options], pass_fds=[write], stderr=subprocess.DEVNULL)
    os.close(write)
    with os.fdopen(read) as number:
        display = number.readline().strip()
    if display:
        return process, display
    process.terminate()
    process.wait()
    return None, ""


@pytest.fixture(scope="session")
def screen():
    """A virtual screen, so that no windows appear on the real one."""
    if os.name == "nt" or sys.platform == "darwin":
        yield
        return
    if not shutil.which("Xvfb"):
        pytest.skip("needs Xvfb")
    process, display = start_xvfb()
    if not display:
        # The folder for display sockets cannot be used, as on WSL, which keeps its
        # own display there. Without it, Xvfb and Tk meet on a socket that has no file.
        process, display = start_xvfb("-nolisten", "unix")
    if not display:
        pytest.skip("Xvfb does not start")
    before = os.environ.get("DISPLAY")
    os.environ["DISPLAY"] = f":{display}"
    yield
    if before is None:
        del os.environ["DISPLAY"]
    else:
        os.environ["DISPLAY"] = before
    process.terminate()
    process.wait()


@pytest.fixture
def open_window(screen, tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setattr(server_window, "POLL_SECONDS", 3600)
    windows, dialogs = [], []
    for kind in ("showinfo", "showerror"):
        monkeypatch.setattr(server_window.messagebox, kind,
                            lambda title, text, **_: dialogs.append(text))
    monkeypatch.setattr(server_window.messagebox, "askokcancel", lambda *a, **k: True)

    def open_it(commands, config=True):
        if config:
            (tmp_path / "config.json").write_text("{}")
        window = server_window.ServerWindow(tk.Tk(), commands)
        window.dialogs = dialogs
        windows.append(window)
        finish(window)
        return window
    yield open_it
    while windows:
        window = windows.pop()
        finish(window)
        window.close()
        window.poller.join()
    # Tcl aborts if another thread happens to collect the old windows
    del window
    gc.collect()


def finish(window):
    """Let the window work until it has nothing left to do."""
    end = time.monotonic() + 10
    window.root.update()
    while window.busy:
        assert time.monotonic() < end, "still busy"
        window.root.update()
        time.sleep(0.01)
    window.root.update()


def press(window, text):
    next(b for b in window.buttons if b.winfo_exists() and b["text"] == text).invoke()
    finish(window)


def shown_texts(widget):
    texts = []
    for child in widget.winfo_children():
        if "text" in child.keys():
            texts.append(str(child["text"]))
        texts += shown_texts(child)
    return texts


def test_first_start_to_pairing(open_window, tmp_path):
    def up(arguments):
        (tmp_path / "config.json").write_text("{}")
        return status()
    commands = Commands(up=up, pair={"ok": True, "code": "pairing text"})
    window = open_window(commands, config=False)
    assert window.welcome.winfo_ismapped() and not window.main.winfo_ismapped()
    assert not window.toggle.winfo_ismapped() and commands.run == []
    press(window, "Set up the server")
    assert window.main.winfo_ismapped() and not window.welcome.winfo_ismapped()
    assert window.head["text"] == "Ready for your phone" and window.toggle["text"] == "Stop"
    assert window.code == "pairing text"
    assert window.engines.get(0, "end") == ("  Stockfish",)


def test_pairing_by_code(open_window):
    commands = Commands(doctor=status(), pair={"ok": True, "code": "x"})
    window = open_window(commands)
    commands.results["pair"] = {"ok": True, "short_code": "482913", "short_code_seconds": 600,
                                "addresses": ["192.168.1.20", "100.64.0.9"]}
    press(window, "Pair by code...")
    assert commands.run[-1] == ["pair", "--short-code"]
    assert "482 913" in window.dialogs[-1] and "Enter Code" in window.dialogs[-1]
    assert "10 minutes" in window.dialogs[-1] and "192.168.1.20 or 100.64.0.9" in window.dialogs[-1]

    commands.results["pair"] = {"ok": True}         # No encryption or no token
    press(window, "Pair by code...")
    assert "cannot pair by a code" in window.dialogs[-1]

    commands.results["doctor"] = STOPPED
    press(window, "Stop")
    before = list(commands.run)
    press(window, "Pair by code...")
    assert window.dialogs[-1] == "Start the server first." and commands.run == before


def test_failed_setup_keeps_the_welcome_page(open_window):
    window = open_window(Commands(up={"ok": False, "error": "No download"},
                                  doctor={"ok": False, "error": "not set up"}), config=False)
    press(window, "Set up the server")
    assert window.welcome.winfo_ismapped() and window.dialogs == ["No download"]


def test_stop_and_start(open_window):
    commands = Commands(doctor=status(), pair={"ok": True, "code": "x"})
    window = open_window(commands)
    commands.results["doctor"] = STOPPED
    press(window, "Stop")
    assert ["down"] in commands.run
    assert window.toggle["text"] == "Start" and window.code == ""
    commands.results["up"] = status()
    window.toggle.invoke()
    finish(window)
    assert window.toggle["text"] == "Stop" and window.code == "x"


def test_problem_with_a_button_and_one_without(open_window):
    commands = Commands(doctor=status(
        check("Server", "fail", "broken", fix="do this",
              action={"label": "Restart", "commands": [["down"], ["up"]]}),
        check("Firewall", "warn", "closed", fix="sudo ufw allow 9998/tcp",
              action={"label": "Allow", "program": ["sudo", "ufw"]}), ok=False))
    window = open_window(commands)
    texts = shown_texts(window.checks.inner)
    assert "Restart" in texts and "do this" not in texts
    assert "Allow" not in texts and "sudo ufw allow 9998/tcp" in texts
    press(window, "Restart")
    assert commands.run.index(["down"]) < commands.run.index(["up"])


def test_buttons_wait_for_running_work(open_window):
    window = open_window(Commands(doctor=status()))
    window.start_work([["doctor"]], "Testing...")
    assert window.toggle.instate(["disabled"])
    window.start_work([["down"]], "Stopping...")        # Ignored
    finish(window)
    assert window.toggle.instate(["!disabled"]) and ["down"] not in window.command.run


def test_access_modes(open_window):
    commands = Commands(doctor=status(), up=status(changed=True))
    window = open_window(commands)
    window.mode.set("tailscale")
    window.apply_access()
    finish(window)
    assert ["up", "--connect", "tailscale"] in commands.run
    assert window.dialogs == []             # No phone has used this server
    window.mode.set("relay")
    window.mode_chosen()
    window.apply_access()
    assert "host name" in window.dialogs.pop()
    window.relay_host.insert(0, "relay.example.org")
    window.seen = (7, {"ip": "1"})
    window.apply_access()
    finish(window)
    assert ["up", "--connect", "relay", "--relay-host", "relay.example.org",
            "--relay-port", "19000"] in commands.run
    assert "Scan the QR code again" in window.dialogs.pop()


def test_engines(open_window, monkeypatch):
    commands = Commands(doctor=status(), up=status())
    window = open_window(commands)
    monkeypatch.setattr(server_window.filedialog, "askopenfilename", lambda **_: "/x/Dragon")
    press(window, "Add engine...")
    assert commands.run.index(["add-engine", "/x/Dragon"]) < commands.run.index(["up"])
    press(window, "Remove")
    assert "Choose an engine" in window.dialogs.pop()
    window.engines.selection_set(0)
    press(window, "Remove")
    assert ["remove-engine", "Stockfish"] in commands.run


def test_changes_made_elsewhere_are_noticed(open_window):
    commands = Commands(doctor=status(), pair={"ok": True, "code": "x"})
    window = open_window(commands)
    event = {"ip": "192.168.1.7", "engine": "Stockfish", "result": "connected",
             "time": time.time()}
    tested = commands.run.count(["doctor"])
    window.polled((7, event))
    assert "192.168.1.7 connected" in window.client["text"]
    assert commands.run.count(["doctor"]) == tested
    commands.results["doctor"] = STOPPED
    window.polled((None, None))
    finish(window)
    assert window.toggle["text"] == "Start"


def test_crash_in_a_command_is_shown(open_window):
    def crash(arguments):
        raise RuntimeError("oops")
    window = open_window(Commands(doctor=crash))
    assert "oops" in window.explanation["text"] and not window.busy


def test_qr_code_has_whole_modules_in_the_space_for_it(open_window):
    pytest.importorskip("qrcode")
    window = open_window(Commands(doctor=status(), pair={"ok": True, "code": "x" * 480}))
    boxes = [window.qr.coords(item) for item in window.qr.find_all()][1:]
    sides = {round(x2 - x1) for x1, _, x2, _ in boxes}
    assert len(sides) == 1 and sides.pop() >= 4
    assert max(box[2] for box in boxes) <= window.qr_size
    assert min(box[0] for box in boxes) >= 0


def test_window_without_a_screen_is_an_error_message(monkeypatch):
    if os.name == "nt" or sys.platform == "darwin":
        pytest.skip("always has a screen")
    monkeypatch.delenv("DISPLAY", raising=False)
    with pytest.raises(server_setup.SetupError, match="No window"):
        server_window.run()


def test_start_at_sign_in(monkeypatch):
    """With a stand-in for the registry, except on Windows."""
    if os.name != "nt":
        values = {}

        class Key:
            def __enter__(self): return self
            def __exit__(self, *error): pass

        class Registry:
            HKEY_CURRENT_USER, REG_SZ = 0, 1
            OpenKey = CreateKey = staticmethod(lambda *a: Key())

            @staticmethod
            def QueryValueEx(key, name):
                if name not in values:
                    raise FileNotFoundError
                return values[name], 1

            @staticmethod
            def SetValueEx(key, name, zero, kind, value):
                values[name] = value

            @staticmethod
            def DeleteValue(key, name):
                if name not in values:
                    raise FileNotFoundError
                del values[name]
        monkeypatch.setitem(sys.modules, "winreg", Registry)
    monkeypatch.setattr(server_window, "RUN_NAME", "ChessUciServerTest")
    assert not server_window.autostart_enabled()
    server_window.set_autostart(True)
    assert server_window.autostart_enabled()
    assert server_window.autostart_command().endswith("window --start-only")
    server_window.set_autostart(False)
    server_window.set_autostart(False)
    assert not server_window.autostart_enabled()
