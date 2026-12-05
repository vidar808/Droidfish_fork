# DroidFish QA system and operational validation

> **Historical evidence:** This report describes its named source snapshot. Later fixes and current acceptance are recorded in [current project status](current-status.md). Its original failures and test counts remain unchanged. Public work is tracked in [GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues).

**Later complete QA:** [source-pinned QA and ticketing handoff](qa-complete-2026-12-05.md) reproduces Rodent failure even with normal initialization and records a board accessibility defect. The narrower observations below retain their historical scope.

Completed 5 December 2026 UTC, for `/var/opt/CHESS`, the local `vidar808/Droidfish_fork` checkout. Other chess projects are excluded. This follows the [project study](project-study-2026-12-05.md); it does not replace or reinterpret that study's frozen evidence.

The project now has a reusable QA entry point covering gameplay, configuration, Android workflows, bundled engines, opening data, the Python engine server, relay and deployment contracts. The capability catalog also makes unautomated UX, device and operational checks visible. This is a working implementation with executed evidence, not just a proposed testing plan.

## Use and structure

Start with:

```bash
python3 qa/run.py --profile quick --strict
python3 qa/run.py --profile server
python3 qa/run.py --profile android --device emulator-5580 --strict
python3 qa/run.py --profile full --device emulator-5580
```

Install the dependencies and prepare a disposable emulator as described in [qa/README.md](../qa/README.md). The [catalog](../qa/capabilities.json) defines **13 suites and 18 capability areas**, with explicit scope and limitations. The [manual register](../qa/manual-checks.md) gives procedures and expected results for remaining capabilities. The [CI workflow](../.github/workflows/qa.yml) runs strict host/server checks and retains reports; it has been added locally and structurally checked, not run on GitHub.

```mermaid
flowchart TD
    R[QA runner and capability catalog] --> H[Java rules, clocks, opening data and server units]
    R --> A[Build APKs, JVM tests and Android instrumentation]
    R --> S[Actual Python server and relay on loopback]
    R --> D[Deployment contracts and optional Docker runtime]
    A --> N[Actual NetworkEngine and Quick Play UI]
    N --> S
    S --> E[Real host Stockfish process]
    A --> B[Installed Stockfish, Rodent and Patricia adapters]
    R --> F[JSON, Markdown, JUnit, hashes and retained failures]
```

The runner gives suites bounded execution and owned process groups. Missing prerequisites, skipped tests, empty reports, failing device cases and changed inputs cannot silently become a complete pass. Android receipts record actual case names and APK hashes, which must match the build in the same invocation. Device/JVM cases and their Python wrappers are counted separately. Actual remote-engine teardown checks that its owned engine processes have exited. Fixtures use temporary synthetic configuration, credentials and certificates; no installed server, private configuration or production service was used.

## Executed results

The principal [combined run](../qa/results/20261205-acceptance/REPORT.md) and [machine-readable manifest](../qa/results/20261205-acceptance/report.json) retain the original outcome. All suites' hashed inputs remained stable during their execution. The combined run **failed** on a Rodent first-search probe, described below; that historical failure has not been relabeled. Its Docker runtime check was skipped because the local daemon was unavailable.

| Area | Observed result |
|---|---|
| Runner accounting, failure parsing and child-process deadline | 8 passed |
| Existing server and relay units | 295 passed |
| Actual Java move generation, perft, FEN and clock arithmetic | 11 passed |
| Bundled opening corpus legality and metadata | 2 passed |
| Docker context/config/source parity and systemd template contracts | 4 passed |
| Selected socket/auth/PSK/multiplex/error/reconnect regressions | 55 passed; 9 `slow` cases deliberately deselected |
| Actual host Stockfish over TCP, TLS and TLS relay; limits, isolation, warm reuse and shutdown | 10 passed |
| Existing Gradle JVM cases | 70 passed |
| Android rules, variations, PGN, clocks, books and offline explorer | 72 passed |
| Android remote adapter, identity/auth refusal, cancellation and Quick Play White/Black | 8 passed |
| Bundled-engine searches in the original combined run | Stockfish and Patricia passed; Rodent crashed |
| Bundled-engine searches following the app's initialization sequence | All 3 passed in the [focused follow-up](../qa/results/20261205-bundled-engines-final/REPORT.md) |
| Fresh container runtime | Skipped: Docker daemon unavailable |

Across the combined run and the corrected, focused normal-workflow follow-up, **385 direct host/protocol cases, 70 JVM cases and 83 Android cases passed**. That is 538 cases, excluding duplicate wrapper counts and repeat attempts. This is a cross-run accounting of exercised scope, not a claim that the original combined run passed or that all project capabilities are qualified. After correcting only the bundled-engine driver, verification was limited to the affected build/engine suite. The app APK was byte-identical between that follow-up and the combined run; the test APK changed. The original Rodent edge case remains a failing diagnostic.

The emulator was Android API 34, x86_64, 720×1280, running read-only without saving snapshots. The tested app APK SHA-256 was `d85564d111ab0b045e31d2a55418999798751ae597f7a0d55b23b2113dff3084`. Runtime identities were **Stockfish 19**, **Rodent IV 0.33** and **Patricia 5.1** in the APK; the separate real server engine was **Stockfish 16**. [Environment receipt](../qa/results/20261205-acceptance/environment.json), [device engine identities](../qa/results/20261205-bundled-engines-final/android-engines.instrumentation.txt), [remote identities/process-cleanup receipts](../qa/results/20261205-acceptance/remote-engine.receipts.jsonl).

The build was incremental and used this machine's prepared SDK/NDK/cache and native artifacts. It establishes the tested debug APK behavior; it does not establish a clean, signed, reproducible release or every ABI. No source was committed, pushed or deployed during this work. Existing concurrent product changes were preserved.

## Findings and changes

**Opening-name lookup defect fixed.** A FEN position could hash first to an unnamed opening-tree prefix, hiding a later named duplicate and producing an empty ECO label. `EcoDb.getEco()` now considers named duplicates before abandoning that position. The inherited FEN regression passes. Three exact naming expectations were also updated for positions explicitly labeled “Petrov's Defense” in the expanded build corpus; the original shorter position retains its older label. The full 72-case device suite passed after these changes.

**Relay regression updated to the current security contract.** An inherited socket test expected a second server to replace an occupied session. The current relay rejects that takeover. The revised test proves rejection preserves the original route, then verifies legitimate registration and bidirectional traffic after the original owner closes. All selected socket cases passed without the earlier subprocess-transport cleanup warnings; the shared fixture now reaps captured pipes before its event loop closes. Historic warm-reattach `xfail` annotations are overridden with `--runxfail` in the runner, so those selected cases must actually pass.

**Rodent native robustness issue remains open.** A first search after `uci`/options/`isready`/`position`, omitting `ucinewgame`, produced SIGSEGV in `librodent4.so`. It also reproduced when run alone. The app's controller sends `ucinewgame` before the first search; the acceptance driver now follows that sequence, and all three engine adapters pass. This corrects the ordinary-workflow test without claiming a native repair. The opt-in probe retains the failing sequence:

```bash
python3 -m qa.android.probe_rodent --device emulator-5580 --output qa/results/rodent-probe
```

The [final probe invocation](../qa/results/20261205-rodent-probe-final/probe-invocation.json) exited **1**, with [actual instrumentation evidence](../qa/results/20261205-rodent-probe-final/rodent-first-search.instrumentation.txt) and [native crash log](../qa/results/20261205-rodent-probe-final/crash.log). The observed Rodent binary Build ID was `24e6321b769c380de65f075a1e96f65003805d18`. The stripped binary did not provide symbolized source locations, so the exact native cause is not established. Investigate initialization with a symbolized/sanitizer build before claiming bare-UCI robustness; current evidence does not demonstrate this crash through the app's ordinary game-start sequence.

**Test infrastructure failures were separated from product failures.** Earlier attempts included an emulator System UI freeze, a popup-root selection mistake in Espresso, and a fixture teardown deadlock. The popup driver now targets the actual spinner popup; the fixture settles clients before waiting for Python 3.12 listener closure. Those attempts remain under [retained attempts](../qa/results/20261205-attempts/). Secondary worker review was advisory; a later implementation-review attempt reached its deadline without a verdict and is not treated as sign-off or test execution.

## Remaining qualification work

Docker image execution still needs a functioning daemon. Deployment contract checks do not replace a fresh Compose installation or an installed systemd account/service test. No public WAN, actual camera QR scan or real-LAN mDNS path was exercised. Token/PSK socket cases and pinned Android token connections have different scopes; unpinned trust policy is not certified by pinned-TLS passes.

The manual register covers all time presets and engine-specific strengths, lifecycle/clock recovery, failing document providers, live authenticated explorer use, tablebases, accessibility, localization, performance/thermal endurance, clean release builds, upgrades and 16 KB devices. These remain gaps. Warm server reuse is not automatic Android in-game reconnect with position and clock restoration.

The next useful automation is the full gameplay-configuration matrix and lifecycle/file-provider failure fixtures. The native Rodent initialization diagnostic and fresh Docker/service qualification are concrete follow-up issues. The existing study's other unresolved findings remain governed by their original evidence and closing disposition.

Generated run evidence is kept locally under ignored `qa/results/`; preserve that directory when sharing this report, or retain the corresponding CI artifacts. The reusable runner, test sources, catalog, manual checks and workflow are ordinary repository files.
