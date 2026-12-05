"""Run the existing Gradle JVM suite and retain its actual cases separately."""
import os
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

from qa.android.capability_support import ROOT


def test_existing_jvm_options_pipe_and_opening_regressions(tmp_path):
    p = subprocess.run(["./gradlew", "--offline", "--no-daemon", "--max-workers=2",
                        ":DroidFishApp:testDebugUnitTest"], cwd=ROOT / "droidfish",
                       capture_output=True, text=True, timeout=240)
    print(p.stdout + p.stderr)
    reports = sorted((ROOT / "droidfish/DroidFishApp/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
    combined = ET.Element("testsuites")
    classes = set()
    for path in reports:
        suite = ET.parse(path).getroot()
        combined.append(suite)
        classes.update(case.get("classname") for case in suite.iter("testcase"))
    output = Path(os.environ.get("QA_RESULTS", str(tmp_path)))
    ET.ElementTree(combined).write(output / "android-jvm.cases.xml", encoding="utf-8", xml_declaration=True)
    assert p.returncode == 0, "Gradle JVM suite failed (see captured output)"
    expected = {"org.petero.droidfish.engine." + name for name in
                ["UCIEngineBaseTest", "UCIOptionsTest", "LocalPipeTest"]}
    expected |= {"org.petero.droidfish.book.LichessExplorerBookTest"}
    assert expected <= classes, f"Existing test classes omitted: {expected - classes}"
