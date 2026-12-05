# DroidFish study evidence

Status: completed study evidence, 5 December 2026 UTC. Scope: the DroidFish fork in `/var/opt/CHESS` only. This directory supports the [project study](../../project-study-2026-12-05.md); it is not a new product roadmap or release acceptance record.

## Contents

| File | Meaning |
|---|---|
| `source-manifest.json` | Hashes/line counts for 77 selected source and input files, their relation to commit `0a22da7c98253d2e28731aa117c9f83f7da088d2`, scope and execution limits |
| `findings.csv` | 32 named findings/proposals, priority, evidence class, source locator, and smallest acceptance check |
| `environment.json` | Python/platform/package versions for the study checks |
| `closing-review.md` | Current disposition of all 32 entries after concurrent source edits; seven source remedies and separate remaining qualification |
| `baseline-source/`, `baseline-source-manifest.json` | 73 retained committed files for stable baseline source citations |
| `closing-source/`, `closing-source-manifest.json` | 79 frozen closing files, including concurrent uncommitted repairs; separate source identity |
| `server-unit.log`, `server-unit.xml` | Existing unit suite: 231 passed, 19 warnings |
| `closing-server-unit.log`, `closing-server-unit.xml` | Frozen changed-source unit suite: 272 passed, 19 warnings; no fresh Android/integration acceptance implied |
| `network-integration.log`, `network-integration.xml` | Selected socket tests: 16 passed, 2 xfailed, 1 deselected, 2 warnings |
| `source_probes.py`, `source-probes.json` | Seven focused server diagnostics using mock processes and a synthetic credential |
| `baseline_probe_replay.py`, `baseline-probe-replay.json` | The same seven observations reproduced against the retained committed baseline |
| `java/StudyProbe.java` | Actual-source move-generation and clock driver |
| `java/R.java`, `java/Pair.java` | Resource-ID and Android Pair stubs for isolated JVM compilation; no chess or clock behavior is stubbed |
| `java/sources.json` | Hashes of actual application sources used by the Java driver |
| `java-compile.log`, `rules-clock.log` | Successful compile and three perft/two clock observations |
| `opening-validation.log` | Existing corpus validator: 4,107 entries, all legal/metadata-valid, no duplicate move sequences |
| `existing-apk-inventory.json` | Existing local debug APK path/size, native entry sizes, sampled ELF load alignment, NNUE size; no whole-artifact hash or source acceptance |
| `report-validation-initial.json` | Retained detection that 11 selected live sources changed during report writing |
| `report-validation.json` | Final document/link/register and frozen-source-integrity checks |

The mocks in `source_probes.py` replace engine processes and writers. They exercise actual server functions. The results establish the bounded conditions in each probe, not measured resource consumption under real engine load. The credentials are synthetic; private runtime configuration/logs were not inspected. That original driver reads the live source path: use `baseline_probe_replay.py` to reproduce the historical findings from stable retained bytes. It is not a changed-source acceptance test.

Two attempted global DeepSeek workers yielded no review: one was terminated by a file-size-limit signal, and one returned only an acknowledgement. Neither supplied accepted findings. The parent performed the review and verification directly. Those runtime attempts are not software-test results.

## Executed commands

The checks ran on CPU 19 with bounded timeouts and isolated temporary outputs under `/var/tmp/droidfish-study-20261205`. The following preserves the substantive commands; the retained logs/XML are the actual results. Run from the named working directory. No emulator, native UCI engine, or public server was started.

Server root, `/var/opt/CHESS/chess-uci-server`:

```bash
python3 -m pytest tests/ -q \
  -o cache_dir=/var/tmp/droidfish-study-20261205/pytest-cache \
  --junitxml=/var/tmp/droidfish-study-20261205/server-unit.xml
```

QA root, `/var/opt/CHESS/qa`:

```bash
python3 -m pytest \
  integration/test_auth_flows.py integration/test_tls.py \
  integration/test_multiplex.py integration/test_session_mgmt.py \
  e2e/test_reconnect.py -q -m 'not slow' \
  -o cache_dir=/var/tmp/droidfish-study-20261205/qa-cache \
  --basetemp=/var/tmp/droidfish-study-20261205/qa-tmp \
  --junitxml=/var/tmp/droidfish-study-20261205/network-integration.xml
```

Project root, `/var/opt/CHESS`:

```bash
python3 book-library/analysis/validate_enhanced_eco.py
python3 docs/studies/2026-12-05/baseline_probe_replay.py
```

The changed-source unit check ran against the copied closing files, so further concurrent live edits could not change its producer:

```bash
python3 -m pytest docs/studies/2026-12-05/closing-source/chess-uci-server/tests/ \
  -c docs/studies/2026-12-05/closing-source/chess-uci-server/pytest.ini -q \
  -o cache_dir=/var/tmp/droidfish-study-20261205/closing-unit-cache \
  --junitxml=docs/studies/2026-12-05/closing-server-unit.xml
```

The Java check compiled the following actual classes with `javac`, using the two retained stubs and driver: `MoveGen`, `Position`, `TextIO`, `Move`, `Piece`, `UndoInfo`, `ChessParseError`, `TimeControl`, `TimeControlData`. The process was bounded to a 192 MiB heap and one active processor. Compiled classes were kept outside the repository. A reproduction from the project root can use:

```bash
study_dir=docs/studies/2026-12-05
probe_classes=/var/tmp/droidfish-study-java-replay
mkdir -p "$probe_classes"
javac -J-Xmx192m -J-XX:ActiveProcessorCount=1 -d "$probe_classes" \
  "$study_dir/java/R.java" "$study_dir/java/Pair.java" \
  "$study_dir/java/StudyProbe.java" \
  droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/{MoveGen,Position,TextIO,Move,Piece,UndoInfo,ChessParseError,TimeControl,TimeControlData}.java
java -Xmx192m -XX:ActiveProcessorCount=1 -cp "$probe_classes" \
  org.petero.droidfish.gamelogic.StudyProbe
```

These examples are verification recipes, not new results. Refresh the source manifest before comparing changed sources. The Python diagnostic contains an explicit `/var/opt/CHESS` source path; adapt it if reproducing on another checkout.

## External references checked

External requirements were checked on 5 December 2026 UTC. They can change; follow the current official source when implementing a release.

- [Linked project](https://github.com/vidar808/Droidfish_fork) and [FPS issue](https://github.com/vidar808/Droidfish_fork/issues/1).
- [Lichess Player contract](https://raw.githubusercontent.com/lichess-org/api/master/doc/specs/tags/openingexplorer/player.yaml): required color, NDJSON updates, endpoint and authentication.
- [Lichess Masters contract](https://raw.githubusercontent.com/lichess-org/api/master/doc/specs/tags/openingexplorer/masters.yaml): endpoint and authentication.
- [Android target SDK](https://developer.android.com/google/play/requirements/target-sdk): API 36 for ordinary new apps/updates in the current published requirement.
- [Android 16 KB pages](https://developer.android.com/guide/practices/page-sizes): native compatibility and the currently published 1 February 2027 Play enforcement date.
- [Android accessibility](https://developer.android.com/guide/topics/ui/accessibility/views/apps-views): recommended 48 dp interactive targets.
- [FIDE rules](https://handbook.fide.com/chapter/e012023): fivefold/75-move automatic draws, distinct from claims.

## Qualification boundary

No fresh APK/Docker build, device installation, real-device gameplay, rendered UX/TalkBack test, native engine match, strength calibration, exhaustive native-code audit, dependency vulnerability audit, or human study was performed. Existing APK inventory is not source-to-binary acceptance. Concurrent repairs are acknowledged with their own source snapshot; they are not repairs made by the study agent. The study agent discarded, committed, pushed, or deployed no existing product changes.
