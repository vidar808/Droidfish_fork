#!/usr/bin/env python3
"""ARM engine conformance under an emulator's ARM translation.

x86_64 emulator images from API 30 onwards can run ARM binaries through
libndk_translation. This takes the ARM engines out of the APK, runs them on the
device and checks the UCI behaviour the app depends on, for every ARM ABI the
device lists:

  handshake   uci -> uciok, isready -> readyok
  styles      Rodent only: its playing styles are offered as a list, and one loads
  search      position + go depth -> a well-formed (and, with python-chess, legal) bestmove
  stop        go infinite, stop -> bestmove
  quit        go infinite, quit -> the process exits
  eof         go infinite, end of input -> the process exits

Stockfish loads its network in place from the installed APK, as the app does
(EvalFile=<apk>@<offset>+<length>). Rodent gets its data folder and environment
as InternalRodent sets them.

The arm64 "stockfish" build uses the ARMv8.2 dot-product instructions; the app
starts "stockfish_nosimd" on CPUs without them (EngineUtil.isSimdSupported).
libndk_translation does not implement them, so a short probe decides: if the
dot-product build stops on an illegal instruction it is reported as skipped and
only stockfish_nosimd is checked, as the app would run it on such a CPU.

  python3 qa/android/arm_engines.py --serial emulator-5568 [--apk APK] [--repeat 3]

Writes qa/results/arm-engines/<serial>.json; exits non-zero on any failure.
"""
import argparse
import json
import os
from pathlib import Path
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import zipfile

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "app.pawncraft"
DEFAULT_APK = ROOT / "droidfish/DroidFishApp/build/outputs/apk/debug/DroidFishApp-debug.apk"
NET = "assets/nn-1a298aa575a0.nnue"
ENGINES = ("stockfish", "stockfish_nosimd", "rodent4", "patricia")
REMOTE = "/data/local/tmp/armqa"
BESTMOVE = re.compile(r"^bestmove ([a-h][1-8][a-h][1-8][qrbn]?)\b")

try:
    import chess  # optional: legality check of the best move
except ImportError:
    chess = None


class Session:
    """One engine process on the device, driven over "adb shell" stdin/stdout."""

    def __init__(self, adb, command):
        self.proc = subprocess.Popen([*adb, "shell", command], stdin=subprocess.PIPE,
                                     stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
        self.lines = queue.Queue()
        self.transcript = []
        threading.Thread(target=self._read, daemon=True).start()

    def _read(self):
        for line in self.proc.stdout:
            line = line.rstrip("\r\n")
            self.lines.put(line)
            if "Illegal instruction" in line or "Segmentation fault" in line:
                self.transcript.append("< " + line)   # also when nobody is waiting
        self.lines.put(None)

    def send(self, text):
        self.transcript.append("> " + text)
        self.proc.stdin.write(text + "\n")
        self.proc.stdin.flush()

    def expect(self, pattern, timeout):
        """Return the first line matching "pattern" (a regex), or raise."""
        regex = re.compile(pattern)
        deadline = time.time() + timeout
        while time.time() < deadline:
            try:
                line = self.lines.get(timeout=max(0.05, deadline - time.time()))
            except queue.Empty:
                break
            if line is None:
                self.exited(5)
                raise AssertionError(f"engine output ended (exit status {self.proc.returncode}) "
                                     f"while waiting for /{pattern}/")
            self.transcript.append("< " + line)
            if regex.search(line):
                return line
        raise AssertionError(f"no /{pattern}/ within {timeout}s")

    def exited(self, timeout):
        try:
            self.proc.wait(timeout=timeout)
            return True
        except subprocess.TimeoutExpired:
            return False

    def close_input(self):
        self.transcript.append("> <end of input>")
        self.proc.stdin.close()

    def kill(self):
        if self.proc.poll() is None:
            self.proc.kill()


def net_location(adb, apk):
    """EvalFile value pointing at the network inside the installed APK."""
    installed = subprocess.run([*adb, "shell", "pm", "path", PACKAGE], capture_output=True,
                               text=True).stdout.strip().splitlines()
    base = next((l[len("package:"):] for l in installed if l.endswith("base.apk")), None)
    if not base:
        raise SystemExit(f"{PACKAGE} is not installed; install {apk} first")
    remote_size = subprocess.run([*adb, "shell", "stat", "-c", "%s", base], capture_output=True,
                                 text=True).stdout.strip()
    if remote_size != str(apk.stat().st_size):
        raise SystemExit(f"installed APK ({remote_size} bytes) is not {apk} ({apk.stat().st_size} bytes)")
    with zipfile.ZipFile(apk) as z:
        info = z.getinfo(NET)
        if info.compress_type != zipfile.ZIP_STORED:
            raise SystemExit("network is compressed in the APK")
    with apk.open("rb") as f:   # data starts after the local file header
        f.seek(info.header_offset)
        header = f.read(30)
        name_len = int.from_bytes(header[26:28], "little")
        extra_len = int.from_bytes(header[28:30], "little")
    return f"{base}@{info.header_offset + 30 + name_len + extra_len}+{info.file_size}"


def push_engines(adb, apk, abi, work):
    with zipfile.ZipFile(apk) as z:
        engines = [e for e in ENGINES if f"lib/{abi}/lib{e}.so" in z.namelist()]
        for engine in engines:
            local = work / abi / engine
            local.parent.mkdir(parents=True, exist_ok=True)
            local.write_bytes(z.read(f"lib/{abi}/lib{engine}.so"))
        rodent = work / "rodent"
        for name in z.namelist():
            if name.startswith("assets/rodent/") and not name.endswith("/"):
                target = rodent / name[len("assets/rodent/"):]
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(z.read(name))
    subprocess.run([*adb, "shell", "rm", "-rf", REMOTE], check=True)
    subprocess.run([*adb, "shell", "mkdir", "-p", REMOTE], check=True)
    for path in (work / abi, work / "rodent"):
        p = subprocess.run([*adb, "push", str(path), REMOTE + "/"], capture_output=True, text=True)
        if p.returncode:
            raise SystemExit(f"push {path} failed: {p.stdout}{p.stderr}")
    subprocess.run([*adb, "shell", "chmod", "755", *(f"{REMOTE}/{abi}/{e}" for e in engines)], check=True)
    return engines


def illegal_instruction(adb, engine, abi, net):
    """True if a depth-4 search stops on an illegal instruction (SIGILL)."""
    s = start(adb, engine, abi, net)
    try:
        s.send("position startpos")
        s.send("go depth 4")
        try:
            s.expect(r"^bestmove ", 60)
            return False
        except AssertionError:
            s.exited(5)
            return s.proc.returncode == 132 or any("Illegal instruction" in l for l in s.transcript)
    finally:
        s.kill()


def command_for(engine, abi):
    exe = f"{REMOTE}/{abi}/{engine}"
    if engine == "rodent4":
        home = f"{REMOTE}/rodent"
        return (f"cd {home} && RODENT4HOME={home}/ RODENT4PERSONALITIES={home}/personalities "
                f"RODENT4BOOKS={home}/books {exe}")
    return exe


def start(adb, engine, abi, net):
    s = Session(adb, command_for(engine, abi))
    s.send("uci")
    s.expect(r"^uciok", 60)   # the first translated run is slow
    if engine.startswith("stockfish"):
        s.send(f"setoption name EvalFile value {net}")
    if engine == "rodent4":
        s.send("setoption name UseBook value false")
    s.send("setoption name Hash value 16")
    s.send("isready")
    s.expect(r"^readyok", 60)
    return s


def check_session(adb, engine, abi, net, results, rep):
    current = []   # the session in use, for the transcript on failure
    try:
        _check(adb, engine, abi, net, results, rep, current)
    except AssertionError as e:
        tail = current[-1].transcript[-8:] if current else []
        raise AssertionError(f"{e}; last exchange: {' | '.join(tail)}") from None


def _check(adb, engine, abi, net, results, rep, current):
    s = start(adb, engine, abi, net)
    current.append(s)
    try:
        results.append(dict(engine=engine, abi=abi, rep=rep, case="handshake", ok=True))
        if engine == "rodent4":
            # The playing styles are files in the folder the app passes; the engine
            # has to find them there, offer them as a list and load the chosen one.
            offered = [l for l in s.transcript if "option name Personality type combo" in l]
            assert offered and " var Morphy" in offered[0], "no list of playing styles offered"
            s.send("setoption name Verbose value true")
            s.send("setoption name Personality value Morphy")
            loaded = s.expect(r"reading personality 'morphy.txt'", 30)
            assert "(success)" in loaded, loaded
            s.send("setoption name Personality value ---")
            s.send("setoption name Verbose value false")
            results.append(dict(engine=engine, abi=abi, rep=rep, case="styles", ok=True))
        moves = ["e2e4", "e7e5", "g1f3"]
        s.send("position startpos moves " + " ".join(moves))
        s.send("go depth 8")
        if engine.startswith("stockfish"):
            using = s.expect(r"NNUE evaluation using", 60)
            assert ".apk@" in using, using
        move = BESTMOVE.search(s.expect(r"^bestmove ", 120)).group(1)
        if chess:
            board = chess.Board()
            for m in moves:
                board.push_uci(m)
            assert chess.Move.from_uci(move) in board.legal_moves, f"illegal bestmove {move}"
        results.append(dict(engine=engine, abi=abi, rep=rep, case="search", ok=True, bestmove=move))

        s.send("position startpos")
        s.send("go infinite")
        time.sleep(1.5)
        s.send("stop")
        s.expect(r"^bestmove ", 15)
        results.append(dict(engine=engine, abi=abi, rep=rep, case="stop", ok=True))

        s.send("go infinite")
        time.sleep(1.0)
        s.send("quit")
        assert s.exited(15), "process still running 15 s after quit"
        results.append(dict(engine=engine, abi=abi, rep=rep, case="quit", ok=True))
    finally:
        s.kill()

    s = start(adb, engine, abi, net)
    current.append(s)
    try:
        s.send("position startpos")
        s.send("go infinite")
        time.sleep(1.0)
        s.close_input()
        assert s.exited(20), "process still running 20 s after end of input"
        results.append(dict(engine=engine, abi=abi, rep=rep, case="eof", ok=True))
    finally:
        s.kill()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, default=DEFAULT_APK)
    parser.add_argument("--repeat", type=int, default=3)
    parser.add_argument("--output", type=Path, default=ROOT / "qa/results/arm-engines")
    args = parser.parse_args()
    adb_bin = shutil.which("adb") or os.path.join(os.environ.get("ANDROID_HOME", "/opt/android-sdk"),
                                                  "platform-tools", "adb")
    adb = [adb_bin, "-s", args.serial]
    abilist = subprocess.run([*adb, "shell", "getprop", "ro.product.cpu.abilist"], capture_output=True,
                             text=True).stdout.strip().split(",")
    abis = [a for a in ("arm64-v8a", "armeabi-v7a") if a in abilist]
    if not abis:
        sys.exit(f"{args.serial} has no ARM translation (ABIs: {', '.join(abilist)})")
    net = net_location(adb, args.apk)
    results, skipped, tested = [], [], {}
    with tempfile.TemporaryDirectory() as tmp:
        for abi in abis:
            engines = push_engines(adb, args.apk, abi, Path(tmp))
            if abi == "arm64-v8a" and "stockfish_nosimd" in engines and \
                    illegal_instruction(adb, "stockfish", abi, net):
                engines.remove("stockfish")
                skipped.append(dict(engine="stockfish", abi=abi, reason="illegal instruction: this CPU or "
                                    "translator lacks the dot-product extension; the app runs "
                                    "stockfish_nosimd here"))
            tested[abi] = engines
            for rep in range(1, args.repeat + 1):
                for engine in engines:
                    try:
                        check_session(adb, engine, abi, net, results, rep)
                    except AssertionError as e:
                        results.append(dict(engine=engine, abi=abi, rep=rep, case="failure", ok=False,
                                            error=str(e)))
                    left = subprocess.run([*adb, "shell", f"pidof {engine} || true"], capture_output=True,
                                          text=True).stdout.strip()
                    if left:
                        results.append(dict(engine=engine, abi=abi, rep=rep, case="leftover", ok=False,
                                            error=f"processes still running: {left}"))
                        subprocess.run([*adb, "shell", f"kill -9 {left}"])
    subprocess.run([*adb, "shell", "rm", "-rf", REMOTE])
    failed = [r for r in results if not r["ok"]]
    args.output.mkdir(parents=True, exist_ok=True)
    summary = dict(serial=args.serial, abis=abis, repeat=args.repeat, checks=len(results),
                   failed=failed, skipped=skipped, results=results, legality_checked=chess is not None)
    (args.output / f"{args.serial}.json").write_text(json.dumps(summary, indent=2) + "\n")
    for item in skipped:
        print(f"{item['abi']} {item['engine']}: skipped ({item['reason']})")
    for abi in abis:
        for engine in tested.get(abi, []):
            mine = [r for r in results if r["engine"] == engine and r["abi"] == abi]
            bad = [r for r in mine if not r["ok"]]
            print(f"{abi} {engine}: {len(mine) - len(bad)}/{len(mine)} checks passed"
                  + "".join(f"\n   FAIL rep {r['rep']}: {r['error']}" for r in bad))
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
