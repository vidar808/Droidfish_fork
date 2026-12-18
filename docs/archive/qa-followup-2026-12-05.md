# DroidFish QA and GitHub follow-up

Completed 5 December 2026 UTC for the DroidFish fork. **The available automated scope passes; external qualification remains in [issue #3](https://github.com/vidar808/Droidfish_fork/issues/3).** This report supersedes the current-status portions of the earlier study/QA handoffs without changing their historical failures.

The verified integration is `72438f92576e211681ed5465bd196481db1891be`. Android initially ran with `--source-ref 121cea2e02707b08fff55ad74c7488feb06737b7`; the server-only repair was then integrated and the affected Android remote suite and slow socket suite rerun against `72438f9`. A separate manifest comparison confirms that every other accepted suite's complete input set already matches the integration commit. Reports retain before/after input hashes. [The published evidence summary](qa-followup-2026-12-05.json) contains case names, counts, digests and source binding.

## Executed acceptance

| Scope | Passed cases | Evidence |
|---|---:|---|
| QA runner / source-reference accounting | 15 | Hosted strict quick/server profiles |
| Server and relay units | 305 | Includes three actual CLI signal/PID regressions |
| Java rules/perft/FEN/clock driver | 11 | Hosted strict quick profile |
| Opening corpus | 2 | Hosted strict quick profile |
| Deployment contracts | 4 | Hosted strict quick/server profiles |
| Socket/auth/error/reconnect regressions | 55 | Hosted strict server profile |
| Slow concurrency/sustained-command regressions | 9 | Source-pinned local rerun after server repair |
| Real Stockfish TCP/TLS/relay/isolation/shutdown | 10 | Hosted strict server profile |
| Fresh container and Compose persistence | 2 | Hosted strict server profile; actual searches across restart/recreation |
| JVM unit cases | 89 | Child JUnit results, excluding the harness wrapper |
| Android rules/files/clocks/books/explorer | 92 | Actual child instrumentation cases |
| Gameplay configuration | 21 | Presets/colors, strength controls, persistence/cancel, Settings clock |
| Android remote adapter and gameplay | 8 | Actual server/relay; repeated after server repair |
| Bundled engine adapters | 3 | Stockfish, Rodent IV and Patricia on x86_64 |
| Board accessibility/keyboard/animation/mate display | 9 | Includes legality, turn availability, pre-draw bounds, promotion, one-touch and capture/mate announcements |
| Actual TalkBack gestures | 1 | Touch exploration/double-tap moves in both board orientations |

No selected acceptance scope above has failed, skipped or expected-failure cases. Wrapper pytest cases and repeated attempts are excluded from the table's child counts. This is not an all-platform release certification or completion of the manual register.

The emulator was API 34, x86_64, 720×1280, with TalkBack `14.2.0.618048417`. The fresh Gradle build compiled the native ABIs; tests executed the installed emulator ABI. Actual TalkBack remained enabled alongside UiAutomation. Android's hidden `injectInputEventToInputFilter` test API was required: ordinary injected input bypasses the accessibility filter and cannot establish TalkBack gesture acceptance. The opt-in wrapper uses `--no-hidden-api-checks` for this disposable test process. Accessibility settings were restored afterward.

The tested app APK SHA-256 is `f9ba11cf6525a155d72fbe3ca51c70b10caf4e92b1e91ab788daa7f6ef04dae2`; test APK SHA-256 is `847c1b3d6d211eb6fcaf7f385c02423317c4d9b298db1a68002cb1446986b10f`. Both remained identical through the post-server-fix remote rerun. APK inspection verified source-identical network/book bytes and 15 engine entries across arm64-v8a, armeabi-v7a, x86 and x86_64, including the non-SIMD fallbacks. ELF class/machine, byte order and plausible size are checked. Header/inventory acceptance does not imply runtime acceptance on every ABI.

The [passing hosted run](https://github.com/vidar808/Droidfish_fork/actions/runs/47487996006) verifies integration `72438f9`. Later documentation-only commits use the same product inputs; inspect the latest master workflow result separately. Hosted artifacts have finite retention, so source/receipt digests and case summaries are retained here. Full local reports/logs are under `/var/opt/CHESS/qa/results/github-sync-20261205/`; they are ignored rather than published.

## Defects and review

[Issue #2](https://github.com/vidar808/Droidfish_fork/issues/2) is implemented by `43fedfa`, `cb17067` and `7b22213`: 64 stable logical squares, flipped geometry, shared controller actions, turn-aware availability and move feedback. A read-only DeepSeek worker reviewed the concrete production diff and identified keyboard-routing, turn-state and initial-layout gaps. Those were fixed and exercised. A follow-up production review found no material issue. The parent verified the findings and the test receipts; the worker did not execute tests or provide a human PR approval.

The new Compose test found [issue #4](https://github.com/vidar808/Droidfish_fork/issues/4). [The retained failed run](https://github.com/vidar808/Droidfish_fork/actions/runs/47486579749) completes the first search, then stalls on idle SIGTERM. Docker kills the process; its successor mistakes the leftover PID `1` for another instance. `7bca1fc92a17b13ccf7d7180a7246dc3ad25a826` wakes the selector through `call_soon_threadsafe`, treats a startup PID file naming the current process as stale, and refuses another live owner with exit status 1. All three real CLI regressions fail against the original source and pass after repair. Independent read-only review accepted the documented single-instance deployment; distinct instances must use distinct PID files. The passing Compose run verifies searches, mounted configuration and named-volume state after restart and recreation.

QA review also led to explicit named UI-case assertions and ELF architecture/stub checks. The shared instrumentation parser already rejects skipped/zero-case runs; a missing TalkBack package is a recorded gap that fails `--strict`. Git LFS handling covers the canonical pointer format used by this repository, comparing hydrated payload SHA-256 with the committed OID. The model is not accepted as pointer text.

Earlier failed keyboard/gesture/one-touch fixtures are preserved locally. The accepted keyboard run uses Android-injected hardware keys; the gesture run uses the actual accessibility filter; the one-touch case uses an unambiguous e4 destination. No earlier failed run was relabeled as passing.

[Issue #1](https://github.com/vidar808/Droidfish_fork/issues/1) has verified final-animation and final-mate-line regressions alongside the existing coalescing/rendering repairs. Physical-device FPS/thermal budgets remain in issue #3. Larger lifecycle, network/account, variant and release checks remain explicitly unqualified in [the manual register](../../qa/manual-checks.md).

## Reproduction and work history

Use [the QA guide](../../qa/README.md), starting with strict `quick` and `server` profiles. The prepared emulator run selected `android-build`, `android-jvm`, `android-core`, `android-gameplay-configuration`, `android-remote-gameplay`, `android-local-engines`, `android-ui` and opt-in `android-talkback`, with an explicit serial and full source reference. Repeat `android-build` plus the affected child suite when source changes; do not reuse another commit's acceptance without comparing complete input manifests.

GitHub Issues is the live queue. Implementation commits reference the corresponding issue; integration preserves those commits and the failed/passing evidence. [The contribution guide](../../CONTRIBUTING.md) documents isolated worktrees, scope ownership, reviews and additive reverts. Historical ignored DF records remain local. No signed release, live account use, WAN exposure or installed system service change was performed by this follow-up.
