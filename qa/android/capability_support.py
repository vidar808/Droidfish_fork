"""Only disposable Android emulators may run the capability acceptance tests."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "org.petero.droidfish.custom"
RUNNER = PACKAGE + ".test/org.petero.droidfish.DroidFishTestRunner"


def adb(*args, timeout=30, binary=False):
    serial = os.environ.get("QA_ANDROID_SERIAL", "")
    if not serial.startswith("emulator-"):
        import pytest  # here, so run_instrumentation.py can import this module without pytest
        pytest.skip("QA_ANDROID_SERIAL must select a disposable emulator")
    return subprocess.run(["adb", "-s", serial, *args], capture_output=True,
                          text=not binary, timeout=timeout)


def install():
    paths = [ROOT / "droidfish/DroidFishApp/build/outputs/apk/debug/DroidFishApp-debug.apk",
             ROOT / "droidfish/DroidFishApp/build/outputs/apk/androidTest/debug/DroidFishApp-debug-androidTest.apk"]
    api = int(adb("shell", "getprop", "ro.build.version.sdk").stdout.strip() or 0)
    for path in paths:
        assert path.is_file(), f"Build current app/test APK first: {path}"
        # Grant runtime permissions at install (Android 5 rejects -g); see run_instrumentation.py.
        p = adb("install", "-r", "-t", *(["-g"] if api >= 23 else []), str(path), timeout=90)
        assert p.returncode == 0 and "Success" in p.stdout, p.stdout + p.stderr
    # These tests create no real user state; only the selected disposable emulator.
    p = adb("shell", "appops", "set", PACKAGE, "MANAGE_EXTERNAL_STORAGE", "allow")
    assert p.returncode == 0, p.stderr
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    return paths


def device_cases(raw):
    """Parse actual per-test completion codes, including a failing run's cases."""
    current, cases = {}, []
    for line in raw.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, _, value = line[len("INSTRUMENTATION_STATUS: "):].partition("=")
            current[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            code = int(line.rsplit(": ", 1)[1])
            if code <= 0 and "class" in current and "test" in current:
                cases.append(dict(classname=current["class"], name=current["test"], code=code,
                                  message=current.get("stack", current.get("stream", ""))))
            current = {}
    return cases


def instrumentation(name, classes, extra=(), timeout=180):
    paths = install()
    installed = {str(path.relative_to(ROOT)): digest(path) for path in paths}
    output = Path(os.environ.get("QA_RESULTS", str(ROOT / "qa/results/manual")))
    output.mkdir(parents=True, exist_ok=True)
    command = ["shell", "am", "instrument", "-w", "-r", "-e", "class", ",".join(classes), *extra, RUNNER]
    p = adb(*command, timeout=timeout)
    raw = p.stdout + p.stderr
    (output / (name + ".instrumentation.txt")).write_text(raw)
    count = re.search(r"OK \((\d+) tests?\)", raw)
    cases = device_cases(raw)
    suite = ET.Element("testsuite", name=name, tests=str(len(cases)))
    for case in cases:
        node = ET.SubElement(suite, "testcase", classname=case["classname"], name=case["name"])
        if case["code"] in (-3, -4):
            ET.SubElement(node, "skipped", message=case["message"])
        elif case["code"] < 0:
            ET.SubElement(node, "failure", message=case["message"]).text = case["message"]
    ET.ElementTree(suite).write(output / (name + ".device.xml"), encoding="utf-8", xml_declaration=True)
    receipt = dict(serial=os.environ.get("QA_ANDROID_SERIAL"), selected_classes=classes,
                   executed_tests=len(cases), failures=sum(c["code"] in (-1, -2) for c in cases),
                   cases=cases, exit_code=p.returncode,
                   passed=p.returncode == 0 and count is not None and bool(cases)
                          and len(cases) == int(count[1]) and all(c["code"] == 0 for c in cases),
                   artifacts=installed)
    if installed != {str(path.relative_to(ROOT)): digest(path) for path in paths}:
        receipt.update(passed=False, reason="APK files changed during instrumentation; not accepted")
    (output / (name + ".receipt.json")).write_text(json.dumps(receipt, indent=2) + "\n")
    if not receipt["passed"]:
        screen = adb("exec-out", "screencap", "-p", binary=True)
        if screen.returncode == 0:
            (output / (name + ".failure.png")).write_bytes(screen.stdout)
    assert receipt["passed"], raw[-12000:]
    assert receipt["executed_tests"] > 0
    return receipt


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()
