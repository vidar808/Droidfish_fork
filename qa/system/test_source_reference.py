"""A named commit must identify the actual input bytes, not just the repository."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys

import pytest
import qa.run as runner


@pytest.fixture
def repo(tmp_path):
    def git(*args):
        return subprocess.run(["git", "-C", str(tmp_path), *args], check=True, capture_output=True, text=True).stdout.strip()
    git("init", "-q")
    git("config", "user.name", "QA fixture")
    git("config", "user.email", "qa-fixture@localhost")
    (tmp_path / "input.txt").write_text("committed bytes\n")
    (tmp_path / "linked.txt").symlink_to("input.txt")
    (tmp_path / "qa").mkdir()
    for name in ["run.py", "pytest.ini", "requirements.txt"]:
        (tmp_path / "qa" / name).write_text("fixture")
    suite = dict(id="probe", cwd=".", requires=[], timeout=2, junit=False, inputs=["input.txt"],
                 command=[sys.executable, "-c", "from pathlib import Path;Path('executed').write_text('yes')"])
    (tmp_path / "qa/capabilities.json").write_text(json.dumps(dict(suites=[suite], profiles={"quick": ["probe"]}, capabilities=[])))
    git("add", "."); git("commit", "-qm", "fixture")
    return tmp_path, git("rev-parse", "HEAD")


def test_reference_hashes_effective_symlink_content(repo):
    path, sha = repo
    ref = runner.SourceReference(path, sha)
    expected = hashlib.sha256((path / "input.txt").read_bytes()).hexdigest()
    assert ref.hash("input.txt") == ref.hash("linked.txt") == expected
    assert ref.hash("uncommitted.txt") is None
    assert ref.inputs(["*.txt"]) == {"input.txt": expected, "linked.txt": expected}


def test_mismatched_source_is_rejected_before_execution(repo, monkeypatch):
    path, sha = repo
    monkeypatch.setattr(runner, "ROOT", path)
    monkeypatch.setattr(runner, "CATALOG", path / "qa/capabilities.json")
    (path / "input.txt").write_text("changed worktree\n")
    out = path / "results"
    assert runner.main(["--source-ref", sha, "--output", str(out)]) == 1
    saved = json.loads((out / "report.json").read_text())
    assert saved["tested_source_commit"] == sha
    assert saved["suites"][0]["reference_mismatches"] == ["input.txt"]
    assert not (path / "executed").exists()


def test_matching_commit_inputs_can_execute(repo, monkeypatch):
    path, sha = repo
    monkeypatch.setattr(runner, "ROOT", path)
    monkeypatch.setattr(runner, "CATALOG", path / "qa/capabilities.json")
    assert runner.main(["--source-ref", sha, "--output", str(path / "results")]) == 0
    assert (path / "executed").read_text() == "yes"


def test_deleted_reference_input_cannot_disappear_from_the_manifest(repo, monkeypatch):
    path, sha = repo
    monkeypatch.setattr(runner, "ROOT", path)
    monkeypatch.setattr(runner, "CATALOG", path / "qa/capabilities.json")
    (path / "input.txt").unlink()
    assert runner.main(["--source-ref", sha, "--output", str(path / "results")]) == 1
    assert not (path / "executed").exists()


def test_recursive_glob_includes_direct_children():
    assert runner.SourceReference.matches("a/Direct.java", "a/**/*.java")
    assert runner.SourceReference.matches("a/b/Deep.java", "a/**/*.java")
    assert not runner.SourceReference.matches("a/b/Deep.java", "a/*.java")


@pytest.mark.parametrize("smudged", [True, False])
def test_lfs_reference_accepts_payload_and_rejects_unhydrated_pointer(repo, monkeypatch, smudged):
    path, _ = repo
    payload = b"real network data\x00" * 2048
    oid = hashlib.sha256(payload).hexdigest()
    pointer = f"version https://git-lfs.github.com/spec/v1\noid sha256:{oid}\nsize {len(payload)}\n"
    (path / "input.txt").write_text(pointer)
    subprocess.run(["git", "-C", str(path), "add", "input.txt"], check=True)
    subprocess.run(["git", "-C", str(path), "commit", "-qm", "LFS pointer fixture"], check=True)
    sha = subprocess.check_output(["git", "-C", str(path), "rev-parse", "HEAD"], text=True).strip()
    assert runner.SourceReference(path, sha).hash("input.txt") == oid
    if smudged:
        (path / "input.txt").write_bytes(payload)
    monkeypatch.setattr(runner, "ROOT", path)
    monkeypatch.setattr(runner, "CATALOG", path / "qa/capabilities.json")
    assert runner.main(["--source-ref", sha, "--output", str(path / "results")]) == (0 if smudged else 1)
    assert (path / "executed").exists() is smudged
