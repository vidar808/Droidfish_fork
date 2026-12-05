# Current DroidFish fork status

Updated 5 December 2026 UTC. Scope: this DroidFish Android fork, its bundled engines, opening data and Python UCI server/relay. Other chess projects are outside scope.

The available automated scope passes. The verified integration is [`72438f9`](https://github.com/vidar808/Droidfish_fork/commit/72438f92576e211681ed5465bd196481db1891be). [The follow-up report](qa-followup-2026-12-05.md) records exact source/artifact identities, 134 Android emulator instrumentation cases, 89 JVM cases, host/server checks, reviews and remaining limits. Historical studies retain their original failures and snapshots.

| Area | Current result |
|---|---|
| Rodent IV | First-search repair in `7e0f1ee`; EOF/shutdown repair in `6ee9961`. Current installed-adapter tests pass. The earlier arm64 translation checks do not qualify physical ARM or 32-bit ARM. |
| Analysis and rendering | Final mate PV and completed animation-frame regressions pass. Physical-device frame/thermal budgets remain separate. |
| Main play board | Square/piece labels, selected/legal destinations, turn-aware actions, keyboard moves, promotion and capture/mate feedback pass. Actual TalkBack 14.2 exploration/double-tap moves pass in both orientations on API 34. [Controls and scope](board-accessibility.md). |
| Remote engine | Actual Android adapter and gameplay tests pass against TCP/TLS/relay fixtures, including a rerun after the server repair. Cross-host routing and pairing remain separate. |
| Server deployment | Real CLI shutdown/PID regressions pass. Fresh container and documented Compose restart/recreation retain configuration/data and complete real searches in [CI run 47487996006](https://github.com/vidar808/Droidfish_fork/actions/runs/47487996006). |
| APK delivery | The [APK workflow](https://github.com/vidar808/Droidfish_fork/actions/workflows/build-droidfish.yml) verifies the full 98,511,183-byte Stockfish network, opening database and all engine ABI headers, and uploads a source/artifact receipt. Use the successful run's source SHA and digest when selecting an APK. |

**Platform, storage and training program (issues #5–#11).** Target SDK 36, NDK r28 with 16 KB-aligned engines, edge-to-edge and predictive back, permission-free storage with file import/export, notification permission, gambit style, repertoire training, thermal pause, Stockfish's network read in place from the APK, and a first `DroidFish.java` extraction. Verified locally on these images:

| Check | Result |
|---|---|
| Emulator matrix (`qa/android/emulators.py`): API 21, 26, 30, 34, 36 and API 36 with 16 KB pages | 132 instrumentation tests on each, 0 failures, including the Syzygy DTZ probe with real 3-4-5 tables. Real-TalkBack and remote-fixture cases run separately. |
| JVM tests, lint gate (`qa/check_lint.py`) | 103 passed; 0 NewApi/MissingSuperCall/MissingPermission issues |
| Debug and release APKs (`inspect_apk.py --require-16k`, `inspect_release.py`) | 64-bit engines 16 KB-aligned; network stored uncompressed; per-ABI APKs carry only their ABI; Play bundle has all ABIs, no all-files permission, and keeps the network uncompressed. The debug-key-signed release APK installs and runs on API 36 without an extracted network copy. |
| Visual check on API 36 | Main screen, settings, board editor and trainer (portrait and landscape) respect system bars. This check found and fixed missing theme colours when Android restores the editor or trainer directly. |

GitHub CI (`android-emulator.yml`, run 47512999385) passes on API 21, 30, 36 and the 16 KB image; the APK and release workflows pass.

Known intermittent results: `MateAnalysisDisplayTest` failed in 2 of about 10 local full runs on API 21 and once in CI on the 16 KB image. The engine's last line of a search (same search id) does not reach the screen, which stays one depth behind. The test now records a timeline and the throttle state on failure. `GameplayConfigurationTest.blackSettingsClockAppliedByActualController` failed once on API 21. Physical ARM devices, signed release upgrades and Play delivery remain to be qualified ([issue #3](https://github.com/vidar808/Droidfish_fork/issues/3)).

[GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues) is the public work queue. [Issue #3](https://github.com/vidar808/Droidfish_fork/issues/3) retains physical ARM, engine personality/variant calibration, installed systemd, real networks/pairing, lifecycle/provider failures, whole-app usability, live accounts, actual tablebases and signed release/upgrade/16 KB qualification. These require additional fixtures or environments; automated passes do not close them.

See [CONTRIBUTING.md](../CONTRIBUTING.md) for ownership, issue-to-commit links, review and reverts, and [the QA guide](../qa/README.md) for repeatable commands. Historical ignored DF records and local artifacts are evidence rather than a second live queue.

Some links inside the historical study reports refer to ignored local artifacts and frozen source copies. Those remain available in the original checkout; the current report and published evidence summary provide the GitHub-visible follow-up.
