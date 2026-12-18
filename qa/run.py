#!/usr/bin/env python3
"""Run bounded, isolated QA suites and report coverage without hiding gaps."""

import argparse
import datetime as dt
import hashlib
import fnmatch
import json
import os
import re
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / "qa/capabilities.json"


class SourceReference:
    """Hash effective input bytes from a Git tree, including symlinks and LFS payloads."""
    def __init__(self, root, ref):
        self.root, self.cache = root, {}
        p = subprocess.run(["git", "rev-parse", "--verify", "--end-of-options", ref + "^{commit}"],
                           cwd=root, capture_output=True, text=True, check=True)
        self.commit = p.stdout.strip()
        tree = subprocess.run(["git", "ls-tree", "-r", "-z", self.commit], cwd=root,
                              capture_output=True, check=True).stdout
        self.entries = {}
        for entry in tree.split(b"\0"):
            if entry:
                attributes, name = entry.split(b"\t", 1)
                mode, kind, oid = attributes.decode().split()
                self.entries[name.decode()] = (mode, kind, oid)

    def blob(self, oid):
        return subprocess.run(["git", "cat-file", "blob", oid], cwd=self.root,
                              capture_output=True, check=True).stdout

    @staticmethod
    def matches(name, pattern):
        parts, rule = name.split("/"), pattern.split("/")
        def match(i, j):
            if j == len(rule):
                return i == len(parts)
            if rule[j] == "**":
                return match(i, j + 1) or (i < len(parts) and match(i + 1, j))
            return i < len(parts) and fnmatch.fnmatchcase(parts[i], rule[j]) and match(i + 1, j + 1)
        return match(0, 0)

    def inputs(self, patterns):
        result = {}
        for name in self.entries:
            if any(self.matches(name, pattern) for pattern in patterns):
                value = self.hash(name)
                if value is not None:
                    result[name] = value
        return result

    def hash(self, name, depth=0):
        if depth > 32:
            raise ValueError("source-ref symlink loop")
        entry = self.entries.get(name)
        if not entry or entry[1] != "blob":
            return None
        mode, _, oid = entry
        if mode == "120000":
            target = self.blob(oid).decode()
            if target.startswith("/"):
                raise ValueError("source-ref input symlink leaves the repository")
            target = os.path.normpath(str(Path(name).parent / target))
            if target == ".." or target.startswith("../"):
                raise ValueError("source-ref input symlink leaves the repository")
            return self.hash(target, depth + 1)
        if oid not in self.cache:
            proc = subprocess.Popen(["git", "cat-file", "blob", oid], cwd=self.root, stdout=subprocess.PIPE)
            try:
                prefix = proc.stdout.read(1024)
                pointer = re.fullmatch(
                    rb"version https://git-lfs.github.com/spec/v1\n"
                    rb"oid sha256:([0-9a-f]{64})\nsize (0|[1-9][0-9]*)\n", prefix)
                if pointer:
                    # Compare the smudged working file with the immutable object OID.
                    # No LFS download or filter execution is needed. An unsmudged
                    # pointer in the worktree will fail this payload comparison.
                    self.cache[oid] = pointer[1].decode("ascii")
                else:
                    digest = hashlib.sha256(prefix)
                    while chunk := proc.stdout.read(1024 * 1024):
                        digest.update(chunk)
                    self.cache[oid] = digest.hexdigest()
            finally:
                proc.stdout.close()
                if proc.wait():
                    raise ValueError("could not read source-ref blob")
        return self.cache[oid]


def source_hashes(patterns):
    paths = set()
    for pattern in patterns:
        for p in ROOT.glob(pattern):
            if p.is_file():
                paths.add(p)
    result = {}
    for path in sorted(paths):
        with path.open("rb") as source:
            result[str(path.relative_to(ROOT))] = hashlib.file_digest(source, "sha256").hexdigest()
    return result


def junit_counts(path):
    if not path.exists():
        return None
    root = ET.parse(path).getroot()
    cases = list(root.iter("testcase"))
    result = dict(tests=len(cases), passed=0, failed=0, errors=0, skipped=0,
                  xfailed=0)
    for case in cases:
        if case.find("failure") is not None:
            result["failed"] += 1
        elif case.find("error") is not None:
            result["errors"] += 1
        elif case.find("skipped") is not None:
            result["skipped"] += 1
            if "xfail" in case.find("skipped").get("type", ""):
                result["xfailed"] += 1
        else:
            result["passed"] += 1
    return result


def verify_device_receipt(result, path, device, expected):
    """A successful wrapper and child XML alone cannot prove what was installed."""
    if not path.is_file():
        if result["status"] == "passed":
            result.update(status="failed", reason="missing Android device receipt")
        return
    result["device_receipt"] = path.name
    try:
        receipt = json.loads(path.read_text())
    except (ValueError, OSError):
        receipt = None
    if not isinstance(receipt, dict):
        if result["status"] == "passed":
            result.update(status="failed", reason="invalid Android device receipt")
        return
    if result["status"] != "passed":
        if receipt.get("reason"):
            result["reason"] = " / ".join(filter(None, (result.get("reason"), str(receipt["reason"]))))
        return
    if not expected:
        result.update(status="failed", reason="missing Android build artifacts")
        return
    if receipt.get("artifacts") != expected:
        result.update(status="source_changed", reason="installed APKs differ from this run's build artifacts")
        return
    cases = receipt.get("cases")
    child = result.get("child_tests") or {}
    if (receipt.get("passed") is not True or receipt.get("serial") != device
            or not isinstance(cases, list) or not cases
            or receipt.get("executed_tests") != len(cases) or len(cases) != child.get("tests")
            or any(not isinstance(case, dict) or case.get("code") != 0 for case in cases)):
        result.update(status="failed", reason="failed or incomplete Android device receipt")


def terminate_group(proc):
    """Stop only the process group created for this suite, including children."""
    try:
        os.killpg(proc.pid, signal.SIGTERM)
    except ProcessLookupError:
        return
    try:
        proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        pass
    # A parent may exit before a child. Always settle the owned group as well.
    try:
        os.killpg(proc.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    proc.wait()


def prerequisites(suite, device):
    missing = []
    for exe in suite.get("requires", []):
        if not shutil.which(exe):
            missing.append(f"{exe} is not on PATH")
    if suite.get("android"):
        if not device or not device.startswith("emulator-"):
            missing.append("select a disposable emulator with --device emulator-NNNN")
        elif shutil.which("adb"):
            try:
                p = subprocess.run(["adb", "-s", device, "shell", "getprop",
                                    "sys.boot_completed"], capture_output=True,
                                   text=True, timeout=8)
                if p.returncode or p.stdout.strip() != "1":
                    missing.append(f"{device} is not fully booted")
            except subprocess.TimeoutExpired:
                missing.append(f"{device} did not answer adb")
    return missing


def save_reports(destination, report, catalog):
    states = {r["id"]: r for r in report["suites"]}
    coverage = []
    for cap in catalog["capabilities"]:
        entries = [states[k] for k in cap["suites"] if k in states]
        if not entries:
            status = "not_run"
        elif any(e["status"] in ("failed", "timed_out", "source_changed")
                 for e in entries):
            status = "failed"
        elif len(entries) != len(cap["suites"]):
            status = "partial"
        elif all(e["status"] == "passed" for e in entries):
            status = "passed_in_scope"
        else:
            status = "gaps"
        coverage.append(dict(cap, status=status))
    report["capabilities"] = coverage
    if report["profile"] == "full" and report["status"] == "passed" and any(
            c["status"] != "passed_in_scope" for c in coverage):
        report["status"] = "passed_with_gaps"
    report["finished_at"] = dt.datetime.now(dt.timezone.utc).isoformat()
    (destination / "report.json").write_text(json.dumps(report, indent=2) + "\n")
    lines = ["# DroidFish QA results", "", f"Status: **{report['status']}**.", "",
             f"Profile: `{report['profile']}`. Source HEAD: `{report['git_head']}`.",
             "", "Passing in scope does not establish unexercised device, network, rating, or release behavior.",
             "", "| Suite | Status | Harness cases | Device/JVM cases | Detail |", "|---|---|---:|---:|---|"]
    if report.get("tested_source_commit"):
        lines[5:5] = [f"Tested source commit: `{report['tested_source_commit']}`. Inputs are compared with that immutable tree.", ""]
    for result in report["suites"]:
        count = result.get("tests") or {}
        detail = result.get("reason", "") or json.dumps(count)
        child = result.get("child_tests") or {}
        child_count = child.get("tests", "—")
        if result.get("child_junit"):
            child_count = f"[{child_count}]({result['child_junit']})"
        lines.append(f"| [{result['id']}]({result['id']}.log) | {result['status']} | "
                     f"{count.get('tests', '—')} | {child_count} | {detail.replace('|', '/')} |")
    lines += ["", "| Capability | Coverage | Scope / limitation |", "|---|---|---|"]
    lines += [f"| {c['name']} | {c['status']} | {c['scope']} |" for c in coverage]
    (destination / "REPORT.md").write_text("\n".join(lines) + "\n")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", choices=["quick", "server", "android", "full"],
                        default="quick")
    parser.add_argument("--suite", action="append", help="run only this suite (repeatable)")
    parser.add_argument("--device", default=os.environ.get("ANDROID_SERIAL"))
    parser.add_argument("--strict", action="store_true", help="fail for skips or missing prerequisites too")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--source-ref", help="require every selected suite input to match this immutable commit")
    parser.add_argument("--list", action="store_true")
    args = parser.parse_args(argv)
    reference = SourceReference(ROOT, args.source_ref) if args.source_ref else None
    catalog = json.loads(CATALOG.read_text())
    known = {s["id"]: s for s in catalog["suites"]}
    names = args.suite or catalog["profiles"][args.profile]
    if set(names) - set(known):
        parser.error("unknown suite(s): " + ", ".join(sorted(set(names) - set(known))))
    if args.list:
        for name, suite in known.items():
            print(f"{name}: {suite['description']}")
        return 0
    stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%S.%fZ")
    destination = (args.output or ROOT / "qa/results" / stamp).resolve()
    destination.mkdir(parents=True, exist_ok=False)
    head = subprocess.run(["git", "rev-parse", "HEAD"], cwd=ROOT,
                          capture_output=True, text=True).stdout.strip()
    report = dict(schema=1, started_at=stamp, profile=args.profile, git_head=head,
                  tested_source_commit=reference.commit if reference else None,
                  device=args.device, status="running", suites=[])
    states = {}
    try:
        for name in names:
            suite = known[name]
            result = dict(id=name, status="running", reason="")
            report["suites"].append(result)
            missing = prerequisites(suite, args.device)
            blocked = [d for d in suite.get("depends", [])
                       if states.get(d, {}).get("status") != "passed"]
            if missing or blocked:
                result.update(status="unavailable", reason="; ".join(
                    missing + ["dependency not passed: " + d for d in blocked]))
                (destination / f"{name}.log").write_text(result["reason"] + "\n")
                print(f"{name}: unavailable — {result['reason']}", flush=True)
                states[name] = result
                continue
            values = dict(python=sys.executable, root=str(ROOT), result=str(destination),
                          device=args.device or "")
            command = [part.format(**values) for part in suite["command"]]
            result["command"] = command
            inputs = suite["inputs"] + ["qa/run.py", "qa/capabilities.json", "qa/pytest.ini", "qa/requirements.txt"]
            before = source_hashes(inputs)
            result["source_before"] = before
            if reference:
                expected = reference.inputs(inputs)
                mismatches = sorted(p for p in set(before) | set(expected) if before.get(p) != expected.get(p))
                result["source_ref_verified"] = not mismatches
                if mismatches:
                    result.update(status="source_changed", reason="inputs differ from --source-ref; not executed",
                                  reference_mismatches=mismatches, source_after=before)
                    (destination / f"{name}.log").write_text(result["reason"] + "\n" + "\n".join(mismatches) + "\n")
                    states[name] = result
                    print(f"{name}: source_changed — source-ref mismatch", flush=True)
                    continue
            env = os.environ.copy()
            env.update(PYTHONDONTWRITEBYTECODE="1", OMP_NUM_THREADS="1",
                       OPENBLAS_NUM_THREADS="1", QA_RESULTS=str(destination),
                       QA_ANDROID_SERIAL=args.device or "")
            started = time.monotonic()
            print(f"{name}: running (limit {suite['timeout']}s)", flush=True)
            with (destination / f"{name}.log").open("w") as log:
                try:
                    proc = subprocess.Popen(command, cwd=ROOT / suite["cwd"], env=env,
                                            stdout=log, stderr=subprocess.STDOUT,
                                            start_new_session=True)
                except OSError as exc:
                    result.update(status="failed", reason=f"could not start suite: {exc}")
                else:
                    try:
                        code = proc.wait(timeout=suite["timeout"])
                        result.update(exit_code=code, status="passed" if code == 0 else "failed")
                    except subprocess.TimeoutExpired:
                        result.update(status="timed_out", reason="suite deadline exceeded")
                    finally:
                        terminate_group(proc)
            result["seconds"] = round(time.monotonic() - started, 3)
            after = source_hashes(inputs)
            result["source_after"] = after
            if before != after:
                result.update(status="source_changed", reason="inputs changed during execution; not accepted")
            if suite.get("junit", True):
                try:
                    counts = junit_counts(destination / f"{name}.xml")
                except ET.ParseError:
                    counts = None
                result["tests"] = counts
                if result["status"] == "passed":
                    if not counts or not counts["tests"]:
                        result.update(status="failed", reason="no executed test cases in JUnit report")
                    elif counts["failed"] or counts["errors"]:
                        result.update(status="failed", reason="JUnit records failures/errors")
                    elif counts["skipped"]:
                        result.update(status="passed_with_gaps", reason="JUnit records skipped/expected-failure cases")
            if suite.get("outputs") and result["status"] == "passed":
                result["artifacts"] = source_hashes(suite["outputs"])
                if not result["artifacts"]:
                    result.update(status="failed", reason="build produced no declared artifacts")
            if suite.get("child_junit"):
                result["child_junit"] = suite["child_junit"]
                try:
                    child = junit_counts(destination / suite["child_junit"])
                except ET.ParseError:
                    child = None
                result["child_tests"] = child
                if result["status"] == "passed" and (not child or not child["tests"]
                        or child["failed"] or child["errors"] or child["skipped"]):
                    result.update(status="failed", reason="child test report missing, empty, failed or skipped")
            if suite.get("device_receipt"):
                receipt_path = destination / suite["device_receipt"]
                verify_device_receipt(result, receipt_path, args.device,
                                      states.get("android-build", {}).get("artifacts", {}))
            states[name] = result
            print(f"{name}: {result['status']}", flush=True)
    except KeyboardInterrupt:
        report["status"] = "interrupted"
        raise
    finally:
        if report["status"] == "running":
            statuses = {r["status"] for r in report["suites"]}
            if statuses & {"failed", "timed_out", "source_changed", "running"}:
                report["status"] = "failed"
            elif statuses - {"passed"}:
                report["status"] = "passed_with_gaps"
            else:
                report["status"] = "passed"
        save_reports(destination, report, catalog)
        print(f"Report: {destination / 'REPORT.md'}", flush=True)
    return 1 if report["status"] == "failed" or (args.strict and report["status"] != "passed") else 0


if __name__ == "__main__":
    sys.exit(main())
