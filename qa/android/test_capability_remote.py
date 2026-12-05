import base64
import json
import os
from pathlib import Path
import subprocess
import sys
import time

import pytest

from qa.android.capability_support import ROOT, instrumentation
from qa.remote.stack import stockfish_path


def test_android_adapter_and_quick_play_with_real_remote_engine(tmp_path):
    try:
        stockfish_path()
    except FileNotFoundError as e:
        pytest.skip(str(e))
    ready = tmp_path / "ready.json"
    logs = tmp_path / "backend.log"
    with logs.open("w") as log:
        proc = subprocess.Popen([sys.executable, "-m", "qa.remote.serve_fixture", "--ready", str(ready)],
                                cwd=ROOT, stdin=subprocess.PIPE, stdout=log,
                                stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 20
            while not ready.exists() and time.monotonic() < deadline and proc.poll() is None:
                time.sleep(.05)
            assert ready.exists(), "backend did not start: " + logs.read_text()[-3000:]
            config = base64.b64encode(ready.read_bytes()).decode()
            receipt = instrumentation("android-remote", ["org.petero.droidfish.RemoteCapabilityTest"],
                                      extra=["-e", "qaConfigB64", config], timeout=240)
            assert receipt["executed_tests"] == 8, "remote/Quick Play scenarios silently omitted"
        finally:
            if proc.stdin:
                proc.stdin.close()
            try:
                proc.wait(timeout=20)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()
            config = json.loads(ready.read_text()) if ready.exists() else {}
            text = logs.read_text()
            for key in ("token", "relaySession"):
                if config.get(key):
                    text = text.replace(str(config[key]), "<synthetic-secret-redacted>")
            result = Path(os.environ.get("QA_RESULTS", str(tmp_path)))
            (result / "android-remote.backend.log").write_text(text)
            assert proc.returncode == 0, "backend teardown failed: " + text[-2000:]
