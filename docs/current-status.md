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

[GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues) is the public work queue. [Issue #3](https://github.com/vidar808/Droidfish_fork/issues/3) retains physical ARM, engine personality/variant calibration, installed systemd, real networks/pairing, lifecycle/provider failures, whole-app usability, live accounts, actual tablebases and signed release/upgrade/16 KB qualification. These require additional fixtures or environments; automated passes do not close them.

See [CONTRIBUTING.md](../CONTRIBUTING.md) for ownership, issue-to-commit links, review and reverts, and [the QA guide](../qa/README.md) for repeatable commands. Historical ignored DF records and local artifacts are evidence rather than a second live queue.

Some links inside the historical study reports refer to ignored local artifacts and frozen source copies. Those remain available in the original checkout; the current report and published evidence summary provide the GitHub-visible follow-up.
