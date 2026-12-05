#!/usr/bin/env python3
"""Install prebuilt debug/test APKs on one emulator and run the instrumentation
suite with `am instrument`, without Gradle (used by CI after a separate build job).

  python3 qa/android/run_instrumentation.py --serial emulator-5554 \\
      --apk app.apk --test-apk test.apk --output results/ [--exclude CLASS ...] [--class C1,C2]

Writes <output>/instrumentation.txt, junit.xml and summary.json; exits non-zero
unless every executed test passed and at least one ran.
"""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parent))
from capability_support import device_cases  # noqa: E402  (same parser as the QA driver)

PACKAGE = "org.petero.droidfish.custom"
RUNNER = PACKAGE + ".test/org.petero.droidfish.DroidFishTestRunner"  # grants permissions
DEFAULT_EXCLUDE = ["org.petero.droidfish.RemoteCapabilityTest",  # needs the Python QA fixture
                   "org.petero.droidfish.tb.ProbeTest"]          # needs Syzygy fixture files


def run(serial, apk, test_apk, output, exclude=None, classes=None, runner_args=(), timeout=3600, log=print):
    """Install both APKs on "serial", run the suite, write the result files and
    return the summary dict (summary["ok"] tells whether everything passed)."""
    adb_bin = shutil.which("adb") or os.path.join(os.environ.get("ANDROID_HOME", "/opt/android-sdk"),
                                                  "platform-tools", "adb")
    adb = lambda *a, timeout=120: subprocess.run([adb_bin, "-s", serial, *a], capture_output=True,
                                                 text=True, timeout=timeout)
    output = Path(output)
    output.mkdir(parents=True, exist_ok=True)
    # sys.boot_completed is set before the package manager and storage work; an
    # install right after it fails with "Failure [0]" on Android 5 (seen in CI).
    deadline = time.time() + 180
    while time.time() < deadline:
        try:
            pm = adb("shell", "pm", "path", "android", timeout=20).stdout
            storage = adb("shell", "test -w /sdcard/ && echo ok", timeout=10).stdout
            if "package:" in pm and "ok" in storage:
                break
        except subprocess.TimeoutExpired:
            pass
        time.sleep(3)
    api = int(adb("shell", "getprop", "ro.build.version.sdk").stdout.strip() or 0)
    for path in (apk, test_apk):
        # Runtime permissions must be granted at install: a grant to the running test
        # process does not give it write access to shared storage on Android 6-10.
        # Android 5 has no runtime permissions and rejects "-g".
        for attempt in range(4):
            p = adb("install", "-r", "-t", *(["-g"] if api >= 23 else []), str(path), timeout=300)
            if p.returncode == 0 and "Success" in p.stdout:
                break
            log(f"{serial}: install {Path(path).name} attempt {attempt + 1} failed: {p.stdout.strip()[-200:]}")
            time.sleep(10)
        else:
            space = adb("shell", "df", "/data").stdout.strip()
            raise RuntimeError(f"{serial}: install {path} failed: {p.stdout}{p.stderr}\n{space}")
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    exclude = DEFAULT_EXCLUDE if exclude is None else exclude
    command = ["shell", "am", "instrument", "-w", "-r"]
    if classes:
        command += ["-e", "class", classes]
    elif exclude:
        command += ["-e", "notClass", ",".join(exclude)]
    for item in runner_args:
        key, _, value = item.partition("=")
        command += ["-e", key, value]
    p = adb(*command, RUNNER, timeout=timeout)
    raw = p.stdout + p.stderr
    (output / "instrumentation.txt").write_text(raw)
    cases = device_cases(raw)
    suite = ET.Element("testsuite", name=f"instrumentation-api{api}", tests=str(len(cases)))
    for case in cases:
        node = ET.SubElement(suite, "testcase", classname=case["classname"], name=case["name"])
        if case["code"] in (-3, -4):
            ET.SubElement(node, "skipped", message=case["message"][:2000])
        elif case["code"] < 0:
            ET.SubElement(node, "failure", message=case["message"][:2000]).text = case["message"]
    ET.ElementTree(suite).write(output / "junit.xml", encoding="utf-8", xml_declaration=True)
    failed = [f"{c['classname']}.{c['name']}: {c['message'].strip()[:300]}"
              for c in cases if c["code"] in (-1, -2)]
    ok = re.search(r"OK \((\d+) tests?\)", raw)
    summary = dict(serial=serial, api=api, tests=len(cases), failed=failed,
                   skipped=sum(c["code"] in (-3, -4) for c in cases),
                   excluded=[] if classes else exclude, classes=classes,
                   completed=bool(ok) or "FAILURES!!!" in raw)
    summary["ok"] = bool(cases) and not failed and summary["completed"]
    (output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    if not summary["completed"]:
        log(f"{serial}: instrumentation did not complete (process crash?)\n" + raw[-3000:])
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", required=True)
    parser.add_argument("--test-apk", required=True)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--exclude", action="append", default=None,
                        help="instrumentation class to skip (default: harness/fixture classes)")
    parser.add_argument("--class", dest="classes", help="run only these comma-separated classes")
    parser.add_argument("--arg", action="append", default=[], metavar="KEY=VALUE",
                        help="instrumentation runner argument, e.g. talkback=true")
    parser.add_argument("--timeout", type=int, default=3600)
    args = parser.parse_args()
    try:
        summary = run(args.serial, args.apk, args.test_apk, args.output, args.exclude, args.classes,
                      args.arg, args.timeout)
    except RuntimeError as e:
        sys.exit(str(e))
    print(f"API {summary['api']}: {summary['tests']} tests, {len(summary['failed'])} failed, "
          f"{summary['skipped']} skipped")
    for name in summary["failed"]:
        print("  FAIL " + name.splitlines()[0])
    sys.exit(0 if summary["ok"] else 1)


if __name__ == "__main__":
    main()
