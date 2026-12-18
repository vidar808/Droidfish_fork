"""Only disposable Android emulators may run the capability acceptance tests."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "app.pawncraft"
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
    return _run(name, {name: classes}, extra, timeout, exact=False)


def grouped_instrumentation(name, groups, *, timeout, extra=()):
    """Install once and run each named group exactly once, with its own deadline."""
    selectors = {
        group: [f"org.petero.droidfish.{cls}#{method}"
                for cls, methods in members.items() for method in methods]
        for group, members in groups.items()
    }
    all_methods = [method for methods in selectors.values() for method in methods]
    assert selectors and all(selectors.values()), "empty instrumentation group"
    assert len(set(all_methods)) == len(all_methods), "duplicate instrumentation method"
    return _run(name, selectors, extra, timeout, exact=True)


def _device_run(selectors, extra, timeout):
    command = ["shell", "am", "instrument", "-w", "-r", "-e", "class", ",".join(selectors), *extra, RUNNER]
    try:
        p = adb(*command, timeout=timeout)
        return p.returncode, p.stdout + p.stderr
    except subprocess.TimeoutExpired as e:
        # subprocess can provide partial output as bytes even in text mode.
        def text(value):
            return value.decode(errors="replace") if isinstance(value, bytes) else value or ""
        return None, text(e.stdout) + text(e.stderr)


def _run(name, groups, extra, timeout, *, exact):
    paths = install()
    installed = {str(path.relative_to(ROOT)): digest(path) for path in paths}
    output = Path(os.environ.get("QA_RESULTS", str(ROOT / "qa/results/manual")))
    output.mkdir(parents=True, exist_ok=True)
    classes = list(dict.fromkeys(s.split("#")[0] for selectors in groups.values() for s in selectors))
    runs, cases = [], []
    receipt = dict(serial=os.environ.get("QA_ANDROID_SERIAL"), selected_classes=classes,
                   artifacts=installed, groups=runs, cases=cases, passed=False)
    raw_path = output / (name + ".instrumentation.txt")
    with raw_path.open("w") as log:
        for group, selectors in groups.items():
            if exact:
                log.write(f"--- {group} (limit {timeout}s) ---\n")
                log.flush()
            started = time.monotonic()
            code, raw = _device_run(selectors, extra, timeout)
            seconds = round(time.monotonic() - started, 3)
            log.write(raw)
            log.flush()
            completed = device_cases(raw)
            cases.extend(completed)
            actual = [c["classname"] + "#" + c["name"] for c in completed]
            counts = re.findall(r"^OK \((\d+) tests?\)\s*$", raw, re.MULTILINE)
            reason = None
            if code is None:
                reason = f"timed out after {timeout}s"
            elif code or any(c["code"] for c in completed):
                reason = "instrumentation failed or skipped cases"
            elif not completed or counts != [str(len(completed))]:
                reason = "missing or inconsistent instrumentation total"
            elif exact and sorted(selectors) != sorted(actual):
                reason = f"expected {selectors}, received {actual}"
            changed = installed != {str(p.relative_to(ROOT)): digest(p) for p in paths}
            if changed:
                reason = "APK files changed during instrumentation"
            runs.append(dict(name=group, selectors=selectors, seconds=seconds, timeout=timeout,
                             executed_tests=len(completed), exit_code=code, passed=not reason, reason=reason))
            receipt.update(executed_tests=len(cases), failures=sum(c["code"] in (-1, -2) for c in cases),
                           exit_code=code, passed=not reason and len(runs) == len(groups))
            if reason:
                receipt["reason"] = f"{group}: {reason}"
            # Checkpoint before starting the next command. A partial run cannot pass.
            _write_results(output, name, receipt)
            if reason:
                try:
                    if code is None:
                        # A killed adb client can leave the instrumented app running.
                        adb("shell", "am", "force-stop", PACKAGE, timeout=10)
                    screen = adb("exec-out", "screencap", "-p", binary=True, timeout=10)
                    if screen.returncode == 0:
                        (output / (name + ".failure.png")).write_bytes(screen.stdout)
                except (OSError, subprocess.TimeoutExpired) as exc:
                    log.write(f"\nFailure diagnostics unavailable: {exc}\n")
                raise AssertionError(f"{receipt['reason']}\n{raw[-12000:]}")
    return receipt


def _write_results(output, name, receipt):
    suite = ET.Element("testsuite", name=name, tests=str(receipt["executed_tests"]))
    for case in receipt["cases"]:
        node = ET.SubElement(suite, "testcase", classname=case["classname"], name=case["name"])
        if case["code"] in (-3, -4):
            ET.SubElement(node, "skipped", message=case["message"])
        elif case["code"] < 0:
            ET.SubElement(node, "failure", message=case["message"]).text = case["message"]
    ET.ElementTree(suite).write(output / (name + ".device.xml"), encoding="utf-8", xml_declaration=True)
    (output / (name + ".receipt.json")).write_text(json.dumps(receipt, indent=2) + "\n")


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()
