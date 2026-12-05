#!/usr/bin/env python3
"""Create, boot, test on and stop the disposable Android emulator matrix.

  python3 qa/android/emulators.py list
  python3 qa/android/emulators.py create  [NAME ...]   # installs images, creates AVDs
  python3 qa/android/emulators.py start   [NAME ...]   # boots headless, prints serials
  python3 qa/android/emulators.py test    [NAME ...] [--class C[,C]] [--talkback] [--tablebases DIR|download]
  python3 qa/android/emulators.py stop    [NAME ...]

`test` builds the debug and test APKs, then runs the whole instrumentation suite
(or the selected classes) on every named emulator at once with
run_instrumentation.py, and writes one JSON summary per device (plus raw output
and JUnit XML in a folder per device) under qa/results/matrix/. Each emulator listens on a fixed port, so its
serial is stable: the same commands work in CI.
"""
import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_instrumentation  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
SDK = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "/opt/android-sdk")

# name -> (system image, console port). Ports are even and fixed: serial emulator-<port>.
MATRIX = {
    "df_api21": ("system-images;android-21;google_apis;x86_64", 5560),      # minSdk
    "df_api26": ("system-images;android-26;google_apis;x86_64", 5562),
    "df_api30": ("system-images;android-30;google_apis;x86_64", 5564),      # scoped storage
    "droidfish_test": ("system-images;android-34;google_apis;x86_64", 5580),  # historical baseline
    "df_api36": ("system-images;android-36;google_apis;x86_64", 5566),      # targetSdk
    "df_api36_16k": ("system-images;android-36;google_apis_ps16k;x86_64", 5568),  # 16 KB pages
}
DEFAULT = ["df_api21", "df_api30", "droidfish_test", "df_api36", "df_api36_16k"]

# Needs the Python QA real-engine fixture: run through qa/run.py --suite android-remote-gameplay.
NEEDS_HARNESS = ["org.petero.droidfish.RemoteCapabilityTest"]
# Syzygy tables for tb.ProbeTest (KNPvKB, KNNvKP and every table reachable from them
# by captures and promotions), about 84 MB. Pushed to /sdcard/DroidFish/rtb.
TABLEBASES = ["KBNvK", "KBNvKB", "KBvK", "KBvKB", "KBvKN", "KBvKP", "KNNvK", "KNNvKB", "KNNvKN",
              "KNNvKP", "KNNvKQ", "KNNvKR", "KNPvK", "KNPvKB", "KNvK", "KNvKN", "KNvKP", "KPvK",
              "KQNvK", "KQNvKB", "KQvK", "KQvKB", "KQvKN", "KRNvK", "KRNvKB", "KRvK", "KRvKB", "KRvKN"]
TABLEBASE_URL = "https://tablebase.lichess.ovh/tables/standard/3-4-5/"


def tool(*parts):
    for candidate in (SDK.joinpath(*parts), SDK / "cmdline-tools/latest/bin" / parts[-1]):
        if candidate.exists():
            return str(candidate)
    found = shutil.which(parts[-1])
    if not found:
        sys.exit(f"{parts[-1]} not found under {SDK}; set ANDROID_SDK_ROOT")
    return found


ADB = lambda: tool("platform-tools", "adb")


def adb(serial, *args, timeout=30):
    return subprocess.run([ADB(), "-s", serial, *args], capture_output=True, text=True, timeout=timeout)


def serial(name):
    return f"emulator-{MATRIX[name][1]}"


def booted(name):
    try:
        return adb(serial(name), "shell", "getprop", "sys.boot_completed", timeout=8).stdout.strip() == "1"
    except subprocess.TimeoutExpired:
        return False


def ready(name):
    """Booted, and the package manager and external storage work: boot_completed is
    set earlier, and an install right after it can fail (seen on Android 5)."""
    if not booted(name):
        return False
    try:
        pm = adb(serial(name), "shell", "pm", "path", "android", timeout=15).stdout
        storage = adb(serial(name), "shell", "test -w /sdcard/ && echo ok", timeout=8).stdout
    except subprocess.TimeoutExpired:
        return False
    return "package:" in pm and "ok" in storage


def create(names):
    images = sorted({MATRIX[n][0] for n in names})
    subprocess.run([tool("cmdline-tools", "latest", "bin", "sdkmanager"), "--install", *images],
                   input="y\n" * 20, text=True, check=True)
    avd_home = Path(os.environ.get("ANDROID_AVD_HOME", Path.home() / ".android/avd"))
    for name in names:
        if (avd_home / f"{name}.avd").is_dir():
            print(f"{name}: exists")
            continue
        subprocess.run([tool("cmdline-tools", "latest", "bin", "avdmanager"), "create", "avd", "-n", name,
                        "-k", MATRIX[name][0], "-d", "pixel_5", "-c", "1024M"],
                       input="no\n", text=True, check=True)   # Android 5-7 need a real SD card image
        config = avd_home / f"{name}.avd/config.ini"
        lines = [l for l in config.read_text().splitlines()
                 if not l.startswith(("hw.ramSize", "disk.dataPartition.size"))]
        config.write_text("\n".join(lines + ["hw.ramSize=3072", "disk.dataPartition.size=6G"]) + "\n")
        print(f"{name}: created")


def start(names, timeout=600):
    log_dir = ROOT / "qa/results/matrix"
    log_dir.mkdir(parents=True, exist_ok=True)
    for name in names:
        if booted(name):
            continue
        port = MATRIX[name][1]
        with open(log_dir / f"{name}.emulator.log", "w") as log:
            subprocess.Popen([tool("emulator", "emulator"), "-avd", name, "-port", str(port), "-no-window",
                              "-no-audio", "-no-boot-anim", "-no-snapshot", "-gpu", "swiftshader_indirect"],
                             stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
    deadline = time.time() + timeout
    pending = list(names)
    while pending and time.time() < deadline:
        pending = [n for n in pending if not ready(n)]
        time.sleep(3)
    if pending:
        sys.exit(f"did not boot within {timeout}s: {', '.join(pending)}")
    for name in names:
        s = serial(name)
        adb(s, "shell", "input", "keyevent", "KEYCODE_WAKEUP")
        adb(s, "shell", "wm", "dismiss-keyguard")
        for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            adb(s, "shell", "settings", "put", "global", key, "0")
        api = adb(s, "shell", "getprop", "ro.build.version.sdk").stdout.strip()
        page = adb(s, "shell", "getconf", "PAGE_SIZE").stdout.strip()
        print(f"{name}: {s} API {api}" + (f" page {page}" if page.isdigit() else ""))


def stop(names):
    for name in names:
        if booted(name):
            adb(serial(name), "emu", "kill")
            print(f"{name}: stopped")


def tablebase_files(source):
    """Local paths of the fixture tables; downloads them into a cache when source is 'download'."""
    if source == "download":
        cache = ROOT / "qa/results/matrix/syzygy"
        cache.mkdir(parents=True, exist_ok=True)
        import urllib.request
        for name in TABLEBASES:
            for ext in (".rtbw", ".rtbz"):
                target = cache / (name + ext)
                if not target.exists():
                    tmp = target.with_suffix(ext + ".part")
                    urllib.request.urlretrieve(TABLEBASE_URL + name + ext, tmp)
                    tmp.rename(target)
        source = cache
    files = [Path(source) / (n + e) for n in TABLEBASES for e in (".rtbw", ".rtbz")]
    absent = [f.name for f in files if not f.is_file()]
    if absent:
        sys.exit(f"tablebase files missing in {source}: {', '.join(absent[:6])}")
    return files


def push_tablebases(names, files):
    for name in names:
        s = serial(name)
        adb(s, "shell", "mkdir", "-p", "/sdcard/DroidFish/rtb")
        listing = adb(s, "shell", "ls", "/sdcard/DroidFish/rtb").stdout.split()
        for f in files:
            if f.name not in listing:
                p = adb(s, "push", str(f), "/sdcard/DroidFish/rtb/", timeout=300)
                if p.returncode:
                    sys.exit(f"{name}: push {f.name} failed: {p.stderr}")


def test(names, classes, talkback, tablebases=None, build=True):
    missing = [n for n in names if not booted(n)]
    if missing:
        sys.exit(f"not booted: {', '.join(missing)} (run start first)")
    excluded = list(NEEDS_HARNESS)
    if tablebases:
        push_tablebases(names, tablebase_files(tablebases))
    else:
        excluded.append("org.petero.droidfish.tb.ProbeTest")
    outputs = ROOT / "droidfish/DroidFishApp/build/outputs/apk"
    apk = outputs / "debug/DroidFishApp-debug.apk"
    test_apk = outputs / "androidTest/debug/DroidFishApp-debug-androidTest.apk"
    if build:
        subprocess.run(["./gradlew", "--console=plain", "-q", ":DroidFishApp:assembleDebug",
                        ":DroidFishApp:assembleDebugAndroidTest"], cwd=ROOT / "droidfish", check=True)
    # One runner per device instead of Gradle's connected test: each install gets the
    # flags its Android version accepts, and one device's lost result stream cannot
    # hide another's results.
    out = ROOT / "qa/results/matrix"
    runner_args = ["talkback=true"] if talkback else []

    def one(name):
        start = time.time()
        try:
            summary = run_instrumentation.run(serial(name), apk, test_apk, out / name, excluded, classes,
                                              runner_args, timeout=5400)
        except Exception as e:  # install failure, timeout
            summary = dict(serial=serial(name), tests=0, failed=[f"runner: {e}"], skipped=0, ok=False)
        summary["minutes"] = round((time.time() - start) / 60, 1)
        (out / f"{name}.json").write_text(json.dumps(summary, indent=2) + "\n")
        print(f"{name}: {summary['tests']} tests, {len(summary['failed'])} failed, "
              f"{summary['skipped']} skipped ({summary['minutes']} min)", flush=True)
        return summary

    with concurrent.futures.ThreadPoolExecutor(len(names)) as pool:
        results = dict(zip(names, pool.map(one, names)))
    for name in names:
        for line in results[name]["failed"]:
            print(f"   FAIL {name}: " + line.splitlines()[0])
    return 0 if all(r["ok"] for r in results.values()) else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["list", "create", "start", "test", "stop"])
    parser.add_argument("names", nargs="*", help="matrix entries (default: %s)" % " ".join(DEFAULT))
    parser.add_argument("--class", dest="classes", help="comma-separated instrumentation classes")
    parser.add_argument("--talkback", action="store_true", help="also run the real-TalkBack test")
    parser.add_argument("--no-build", action="store_true", help="test the APKs already built")
    parser.add_argument("--tablebases", metavar="DIR|download",
                        help="run tb.ProbeTest with Syzygy fixture tables from DIR (or download them)")
    args = parser.parse_args()
    unknown = [n for n in args.names if n not in MATRIX]
    if unknown:
        sys.exit(f"unknown: {', '.join(unknown)}; known: {', '.join(MATRIX)}")
    names = args.names or DEFAULT
    if args.command == "list":
        for name, (image, port) in MATRIX.items():
            print(f"{name:16} emulator-{port}  {image}  {'booted' if booted(name) else ''}")
    elif args.command == "create":
        create(names)
    elif args.command == "start":
        start(names)
    elif args.command == "stop":
        stop(names)
    else:
        sys.exit(test(names, args.classes, args.talkback, args.tablebases, build=not args.no_build))


if __name__ == "__main__":
    main()
