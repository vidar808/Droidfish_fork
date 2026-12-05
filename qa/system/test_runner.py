"""The orchestrator must not turn skipped, empty, or failing results green."""
import json
import os
from pathlib import Path
import sys

import qa.run as runner

from qa.run import junit_counts, save_reports, source_hashes
from qa.android.capability_support import device_cases


def test_junit_preserves_failure_error_and_expected_failure(tmp_path):
    xml = tmp_path / "results.xml"
    xml.write_text('''<testsuites><testsuite>
      <testcase name="pass"/><testcase name="fail"><failure/></testcase>
      <testcase name="error"><error/></testcase>
      <testcase name="skip"><skipped/></testcase>
      <testcase name="xfail"><skipped type="pytest.xfail"/></testcase>
    </testsuite></testsuites>''')
    assert junit_counts(xml) == dict(tests=5, passed=1, failed=1, errors=1, skipped=2, xfailed=1)


def test_empty_and_missing_reports_do_not_invent_cases(tmp_path):
    assert junit_counts(tmp_path / "missing.xml") is None
    p = tmp_path / "empty.xml"
    p.write_text('<testsuite/>')
    assert junit_counts(p)["tests"] == 0


def test_full_profile_keeps_uncovered_capability_visible(tmp_path):
    report = dict(profile="full", status="passed", git_head="test", suites=[dict(id="a", status="passed", tests={})])
    catalog = dict(capabilities=[dict(name="not automated", suites=[], scope="manual")])
    save_reports(tmp_path, report, catalog)
    saved = json.loads((tmp_path / "report.json").read_text())
    assert saved["status"] == "passed_with_gaps"
    assert saved["capabilities"][0]["status"] == "not_run"


def test_partial_suite_selection_does_not_pass_entire_capability(tmp_path):
    report = dict(profile="quick", status="passed", git_head="test", suites=[dict(id="a", status="passed", tests={})])
    catalog = dict(capabilities=[dict(name="two boundaries", suites=["a", "b"], scope="both")])
    save_reports(tmp_path, report, catalog)
    assert report["capabilities"][0]["status"] == "partial"


def test_android_failure_is_counted_even_when_am_exits_successfully():
    raw = '''INSTRUMENTATION_STATUS: class=org.example.Check
INSTRUMENTATION_STATUS: test=positive
INSTRUMENTATION_STATUS_CODE: 1
INSTRUMENTATION_STATUS: class=org.example.Check
INSTRUMENTATION_STATUS: test=positive
INSTRUMENTATION_STATUS_CODE: 0
INSTRUMENTATION_STATUS: class=org.example.Check
INSTRUMENTATION_STATUS: test=negative
INSTRUMENTATION_STATUS_CODE: 1
INSTRUMENTATION_STATUS: class=org.example.Check
INSTRUMENTATION_STATUS: test=negative
INSTRUMENTATION_STATUS: stack=java.lang.AssertionError: actual observed failure
INSTRUMENTATION_STATUS_CODE: -2
INSTRUMENTATION_CODE: -1'''
    cases = device_cases(raw)
    assert len(cases) == 2
    assert [c["code"] for c in cases] == [0, -2]
    assert "AssertionError" in cases[1]["message"]


def test_source_manifest_binds_its_inputs():
    hashes = source_hashes(["qa/run.py"])
    assert set(hashes) == {"qa/run.py"}
    assert len(hashes["qa/run.py"]) == 64


def test_failure_remains_visible_in_partially_run_capability(tmp_path):
    report = dict(profile="quick", status="failed", git_head="test", suites=[dict(id="a", status="failed", tests={})])
    catalog = dict(capabilities=[dict(name="two boundaries", suites=["a", "b"], scope="both")])
    save_reports(tmp_path, report, catalog)
    assert report["capabilities"][0]["status"] == "failed"


def test_suite_deadline_stops_its_child_and_keeps_failure(tmp_path, monkeypatch):
    pid_file = tmp_path / "child.pid"
    script = ("import subprocess,sys,time;from pathlib import Path;"
              "p=subprocess.Popen([sys.executable,'-c','import time;time.sleep(60)']);"
              "Path(sys.argv[1]).write_text(str(p.pid));time.sleep(60)")
    suite = dict(id="deadline", command=[sys.executable, "-c", script, str(pid_file)],
                 cwd=".", timeout=1, inputs=[], junit=False)
    catalog = tmp_path / "catalog.json"
    catalog.write_text(json.dumps(dict(suites=[suite], profiles={"quick": ["deadline"]}, capabilities=[])))
    monkeypatch.setattr(runner, "ROOT", tmp_path)
    monkeypatch.setattr(runner, "CATALOG", catalog)
    output = tmp_path / "results"
    assert runner.main(["--output", str(output)]) == 1
    saved = json.loads((output / "report.json").read_text())
    assert saved["suites"][0]["status"] == "timed_out"
    assert pid_file.exists(), "deadline helper never started"
    child_stat = Path("/proc") / pid_file.read_text() / "stat"
    # A briefly unreaped zombie has exited and consumes no worker resources.
    assert not child_stat.exists() or child_stat.read_text().split(") ", 1)[1][0] == "Z"
