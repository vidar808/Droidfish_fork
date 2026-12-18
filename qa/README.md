# DroidFish project QA

Open work is tracked in [GitHub Issues](https://github.com/vidar808/pawncraft/issues). See [current status](../docs/development/current-status.md) and [the commit/review workflow](../CONTRIBUTING.md).

The entry point is `qa/run.py`. It coordinates the Android app, gameplay model, engines, opening data, Python server, relay and deployment checks in this repository. The machine's other chess projects are outside scope. The older socket and engine suites described below remain available.

## Run the capability profiles

From the repository root, use Python **3.12+**, a JDK and a virtual environment:

```bash
python3 -m venv .venv-qa
.venv-qa/bin/python -m pip install -r qa/requirements.txt -r chess-uci-server/requirements.txt
.venv-qa/bin/python qa/run.py --profile quick --strict
.venv-qa/bin/python qa/run.py --profile server
.venv-qa/bin/python qa/run.py --list
```

The tests of the server window also need Tkinter and a virtual screen (`sudo apt install python3-tk xvfb`); without them they are skipped.

| Profile | What runs | Extra requirements |
|---|---|---|
| `quick` | Runner regressions, server units, actual Java move generation/perft and clock arithmetic, opening-corpus checks, deployment contracts | JDK (`java`, `javac`) |
| `server` | Existing socket/auth/PSK/error/reconnect tests, actual Stockfish via TCP/TLS/relay, concurrent sessions, limits, warm reuse, shutdown, deployment, fresh container and Compose persistence acceptance | OpenSSL, real Stockfish, working Docker for the container check |
| `android` | Current debug/test APK build, existing JVM cases, on-device rules/PGN/game-tree/clock/book cases, actual `NetworkEngine`, Quick Play as White/Black, all three bundled engine adapters, book selection and import recovery, square semantics/keyboard moves, terminal animation and mate display | Prepared Android SDK/NDK/Gradle cache, JDK, adb, OpenSSL, host Stockfish, disposable API 34 x86_64 emulator |
| `full` | Every catalog suite, including slow socket cases and the gameplay-configuration matrix, with remaining manual capabilities visible | All prerequisites above |

Real remote-engine checks find Stockfish on PATH or `/usr/games/stockfish`; set `QA_STOCKFISH=/absolute/path/to/stockfish` to select another executable. This host engine is separate from the APK's bundled engines. Missing engines are recorded as skips. The test stack binds loopback on ephemeral ports and creates temporary certificates and synthetic credentials. It starts the actual server/relay code with temporary configuration, not your installed service or private config.

For Android, boot a **disposable emulator**, confirm it is ready and explicitly select its serial:

```bash
adb -s emulator-5580 shell getprop sys.boot_completed
.venv-qa/bin/python qa/run.py --profile android --device emulator-5580 --strict
.venv-qa/bin/python qa/run.py --profile full --device emulator-5580
```

The capability driver refuses physical-device serials. It installs debug/test APKs, grants the app its test storage access and changes disposable app/game preferences; do not select an emulator holding valuable state. It wakes/unlocks the emulator. Disable system animations and wait for System UI to settle before a UI run. The built APK must include the selected emulator's ABI. Android builds run offline with two Gradle workers; prepare this fork's dependencies, SDK/NDK and native engine/model assets first. An incremental debug build does not qualify clean release builds or every advertised ABI.

Select a bounded subset with repeated `--suite`. Android child suites require a successful `android-build` in the **same invocation**:

```bash
.venv-qa/bin/python qa/run.py --suite remote-real-engine --strict
.venv-qa/bin/python qa/run.py --suite android-build --suite android-core --device emulator-5580 --strict
```

## Emulator matrix

`qa/android/emulators.py` runs the whole instrumentation suite on several Android versions at once. Each emulator has a fixed port, so serials are stable:

| Name | Serial | Image | Why |
|---|---|---|---|
| `df_api21` | emulator-5560 | API 21 x86_64 | minSdk (real SD card image) |
| `df_api26` | emulator-5562 | API 26 x86_64 | runtime storage permission era |
| `df_api30` | emulator-5564 | API 30 x86_64 | scoped storage / all-files access |
| `droidfish_test` | emulator-5580 | API 34 x86_64 | historical baseline |
| `df_api36` | emulator-5566 | API 36 x86_64 | targetSdk: edge-to-edge, predictive back |
| `df_api36_16k` | emulator-5568 | API 36 x86_64, 16 KB pages | Play's 16 KB page requirement |

```bash
python3 qa/android/emulators.py create                 # installs images, creates AVDs
python3 qa/android/emulators.py start                  # boots the default set headless
python3 qa/android/emulators.py test --tablebases download   # builds, then tests; or a local Syzygy 3-4-5 folder
python3 qa/android/emulators.py test df_api36 --class org.petero.droidfish.StorageAccessTest
python3 qa/android/emulators.py stop
```

`test` builds the debug and test APKs (skip with `--no-build`), then runs `qa/android/run_instrumentation.py` on every device in parallel and writes `qa/results/matrix/<name>.json` plus the raw output and JUnit XML in `qa/results/matrix/<name>/`. A `--class` value can name one method as `Class#method`. `RemoteCapabilityTest` needs the Python real-engine fixture and runs only through `qa/run.py --suite android-remote-gameplay`. `tb.ProbeTest` runs only with `--tablebases`: the tool pushes the 28 Syzygy tables (84 MB) that its positions reach, from a local folder or from the public Lichess mirror. Runtime permissions are granted at install (`adb install -g`, Android 6 and later; Android 5 rejects the flag). Granting the storage permission to the already running test process is not enough: Android 6-10 then report it as held while shared storage stays read-only for that process. `DroidFishTestRunner` grants all-files access (Android 11+) and the notification permission (13+) before the first test. This is why the matrix does not use Gradle's `connectedDebugAndroidTest`, whose install flags apply to every device alike.

Instrumentation tests must run on the minimum SDK: avoid `java.nio.file`, `File.toPath()`, streams, `String.join`, `Map.computeIfAbsent` and `getUiAutomation(int)` without a version check (use `TestFiles`). `qa/check_lint.py` fails the CI build on app-side `NewApi`, `MissingSuperCall` and `MissingPermission` lint issues.

The [Android emulator workflow](../.github/workflows/android-emulator.yml) builds once and runs the suite on API 21, 30, 36 and the 16 KB image with `qa/android/run_instrumentation.py`, which needs only adb and the prebuilt APKs. It runs on pushes that touch the app or Android QA, weekly, and on demand.

UI tests wait for window focus, for a finished activity to be destroyed, and for each menu or dialog a click opens (`TestWindows` in the test sources). On a loaded device these steps take longer than Espresso's idle check covers, which is how the Android 5 quick-play clock test failed once. Before calling a test flaky, run it in a loop under load: start 20 busy host processes and repeat one class with `adb shell am instrument -w -r -e class ...` (one `am instrument` per device at a time: a second one force-stops the first).

### ARM engines under translation

The x86_64 emulators run the app's x86_64 engines. The images from API 30 also run ARM binaries through `libndk_translation`, so the shipped arm64 engines can be checked without a phone (the `df_api36_16k` image lists `arm64-v8a`):

```bash
python3 qa/android/arm_engines.py --serial emulator-5568 --repeat 3
```

It takes the ARM engines out of the installed debug APK and, for every ARM ABI the image lists, runs Stockfish (network read in place from the APK, as the app does), Rodent IV (with its data folder and environment, as `InternalRodent` sets them) and Patricia through the UCI handshake, a depth-8 search with a legal best move (python-chess, if installed), `stop` during `go infinite`, `quit` during a search, and end of input during a search; the process must exit in the last two cases and none may be left running. Results go to `qa/results/arm-engines/<serial>.json`. Translation shows behaviour, not phone speed or ARM-specific memory-ordering faults: physical devices stay in issue #3.

### Physical devices

The same suite runs on a phone with USB debugging enabled, on a device without valuable DroidFish data (the tests change settings and files of the installed app; the capability driver refuses physical serials for that reason):

```bash
adb devices                                            # note the serial
(cd droidfish && ./gradlew :DroidFishApp:assembleDebug :DroidFishApp:assembleDebugAndroidTest)
python3 qa/android/run_instrumentation.py --serial <serial> \
  --apk droidfish/DroidFishApp/build/outputs/apk/debug/DroidFishApp-debug.apk \
  --test-apk droidfish/DroidFishApp/build/outputs/apk/androidTest/debug/DroidFishApp-debug-androidTest.apk \
  --output qa/results/device
```

Record the device model, Android version and ABI with the results in [issue #3](https://github.com/vidar808/pawncraft/issues/3).

### Release outputs

`qa/inspect_release.py` checks the [release workflow](../.github/workflows/release.yml) outputs: per-ABI APKs contain exactly their ABI's engines, the universal APK all four, the Play bundle every ABI without the all-files permission, and signatures verify when signing secrets are configured.

## Results and acceptance

For commit-bound acceptance, pass `--source-ref <full-commit-sha>`. The runner refuses missing, extra or changed suite inputs against that immutable Git tree, including effective symlink contents and canonical Git LFS payload OIDs. Hydrate the Stockfish network with `git lfs pull`; an unhydrated pointer is rejected rather than accepted as model data. Run in an isolated worktree when the shared checkout is being edited. Git HEAD alone does not identify an uncommitted overlay.

Every invocation creates a new ignored `qa/results/<UTC timestamp>/` directory, or the new path passed with `--output`. Read `REPORT.md` for the capability map and `report.json` for commands, source SHA-256 manifests, durations and outcomes. Each suite retains stdout/stderr and JUnit XML. Device suites retain raw instrumentation output, per-device-case XML, receipts with actual case names and tested APK hashes, and a screenshot on failure. JVM cases have their own combined XML. Harness cases and nested device/JVM cases are reported separately to avoid double counting.

`passed` means the selected automated scope passed. `passed_with_gaps` includes missing tools, skips/xfails or, for `full`, capabilities with no automated coverage. `failed`, `timed_out` and `source_changed` are failures. No-case reports fail. `--strict` makes gaps fail the command too; a `full --strict` run will remain non-green until the manual-only capabilities gain automation. Ordinary runs return nonzero for failures and zero for an explicitly reported gap. The JSON report is the authority for which state occurred.

The runner hashes relevant inputs before/after each suite; changing inputs invalidates that suite's acceptance. Android receipts must match the APKs produced in the same invocation. Reports describe the tested working tree, which can contain uncommitted changes; the Git HEAD alone is insufficient. Native libraries left from earlier builds are distinguished by tested APK hashes, not assumed to match a clean rebuild.

Each suite has a deadline and its own process group. The runner terminates that owned group on exit or timeout, including inherited children. The new fixtures do not detach backend/engine processes, and actual-engine teardown checks for leaked PIDs. This is process cleanup on Linux, not a sandbox for arbitrary programs that deliberately detach or create external resources. Docker/Compose acceptance removes only its uniquely named test resources in normal teardown; Compose also checks restart and container recreation with a persistent named data volume and a synthetic mounted configuration; use a disposable Docker environment for hard host interruptions. No global process kills or production service restarts are used.

The bounded protocol profile selects `not slow` and excludes automatic discovery of arbitrary installed engines. The `full` profile also runs the separate `protocol-slow` suite. Its command and deselection count stay in the evidence. Run the inherited `slow` tests explicitly for additional sustained-command/load checks; they are not a substitute for the device endurance measurements in the manual register.

Bundled-engine acceptance follows the app's `ucinewgame` initialization sequence. The Rodent first-search crash without that command was repaired in `7e0f1ee`; EOF during search was repaired in `6ee9961`. Retain the separate bare-UCI probe as a regression rather than treating the historical crash as an expected failure:

```bash
# Build the current test APK first; always select a new output directory.
.venv-qa/bin/python -m qa.android.probe_rodent --device emulator-5580 --output qa/results/rodent-probe
```

### Android test groups

The following suites each install the two APKs once. Each group starts its own instrumentation process. The order below follows the runner. Limits are in seconds. Pytest allows an additional 60 seconds for setup and reporting. The outer runner allows another 30 seconds for process startup and shutdown.

| Suite | Groups and case counts | Per group | Pytest | Runner |
| --- | --- | ---: | ---: | ---: |
| `android-gameplay-configuration` | White presets (6), Black presets (6), settings and strength (9) | 90 | 330 | 360 |
| `android-connections` | Server list (3), connection checks (5), board recovery (4), pairing by code (6) | 180 | 780 | 810 |
| `android-ui` | Board and animation (8), history and recovery (13), editing (9), headers (6), final mate line (1) | 120 | 660 | 690 |
| `android-talkback` (opt-in) | Board, rotation and editing (1), fixed header result (1), opening book (1) | 120 | 420 | 450 |

Open `*.receipt.json` for the case list, APK hashes, serial, group timings and outcome. Configuration uses the prefix `android-configuration`. Each command appends to `*.instrumentation.txt` under its group name. The receipt and device JUnit file record the cases completed so far. A missing, repeated, skipped or failed method, an incomplete total or a deadline stops the suite. A partial receipt remains a failure even when the cases that finished passed. Keep failed artifacts and use a new output directory for any repeat.

When adding or renaming a device test, update its group in `qa/android/test_capability_*.py` and the corresponding checks in `qa/system/test_android_groups.py`. The runner sends explicit method names to Android. Groups do not share a running activity or depend on state left by a previous group.

`android-connections` runs the app’s server list, connection-test and pairing dialogs with temporary servers inside the emulator. The discovery tests use a dedicated QA service type. Keep this separate from `android-remote-gameplay`, which exercises the real engine. The installed-engine suite checks all three bundled engines and verifies that Rodent lists and loads a playing style.

`android-ui` checks accessible squares, keyboard navigation, the displayed animation frame and the final mate line. It also covers repeated moves across variations, scrolling and stale actions, editing and cancellation, unfinished positions, game recovery and failed PGN saves. The header cases cover mate, forced draws, editable results, cancellation and PGN round trips with annotations. See UX-02d for a compact display and spoken feedback check. For physical keyboard, process termination and file provider coverage see UX-02b, GAME-04 and DATA-02 in [the manual checks](manual-checks.md).

`android-books` runs `BookChooserTest` separately so its dialog transitions have their own results. It exercises keyboard selection, cancellation, missing and restored sources, the board warning after file loss, and invalid imports with a simulated document picker. Run it with `python qa/run.py --suite android-build --suite android-books --device emulator-5580 --strict`. It uses synthetic files and needs no account. Check a real provider and large text separately with BOOK-01a.

Actual TalkBack is opt-in because prepared emulators may not include it. On a disposable emulator with Google's TalkBack package installed, run:

```bash
.venv-qa/bin/python qa/run.py --suite android-build --suite android-talkback --device emulator-5580 --strict
```

The three cases use TalkBack touch exploration and double taps through Android’s input-filter test API. The first plays moves from both sides, rotates the board and editor, follows an annotated variation and opens Edit Game. The second opens Edit Headers and explores the score and explanation for a main line that ends in checkmate. The third opens Select Opening Book, activates ECO openings and checks the saved preference on return. The drawer shares the board window. The test waits for accessibility focus inside that drawer and checks that the intended row stays in place. A chooser must have its own focused window. After rotation, the test waits for the new window bounds to stay stable for 500 ms. A window change restarts that interval. Waiting never repeats the activation.

Search `android-talkback.instrumentation.txt` for `boardGesture=` to follow the window IDs, elapsed waits, explored targets and verified focus. The first number is Android uptime in milliseconds. A missing package is a coverage gap. The test restores accessibility settings on normal teardown. If an emulator or instrumentation process is killed, check its service settings before reuse. Verify spoken feedback and the experience of changing windows separately with UX-02c.

The capability map is [capabilities.json](capabilities.json). Device and release checks remain in [manual-checks.md](manual-checks.md) and [issue #3](https://github.com/vidar808/pawncraft/issues/3). Passing loopback tests does not establish public WAN routing, real-camera pairing, rating calibration or process-death recovery.

[GitHub Actions QA](../.github/workflows/qa.yml) runs strict quick/server profiles and retains reports for 14 days. [The APK workflow](../.github/workflows/build-droidfish.yml) separately builds the app with hydrated LFS assets. Android and release acceptance require explicitly prepared runtimes; a successful host workflow alone does not qualify them. Preserve source, build-run and artifact hashes when attaching evidence to an issue.

## Existing server and engine suites

Dedicated QA testing suite for the Chess UCI Server and relay server. Tests the server's TCP handling, UCI protocol relay, authentication, TLS, session management, multiplexing, and error recovery using real socket connections and a mock UCI engine.

## Structure

```
qa/
├── conftest.py                  # Shared pytest fixtures (server, relay, configs)
├── pytest.ini                   # Pytest configuration
├── requirements.txt             # Test dependencies
│
├── fixtures/                    # Test helpers
│   ├── mock_engine.py           # Mock UCI engine (responds to uci, go, isready, etc.)
│   ├── mock_client.py           # Async TCP client helper for server interactions
│   └── certs/                   # Pre-generated test TLS certificates
│       ├── test.crt
│       └── test.key
│
├── integration/                 # Server component tests over real TCP
│   ├── test_server_lifecycle.py # Startup, shutdown, PID file management (6 tests)
│   ├── test_auth_flows.py       # Token and PSK authentication (6 tests)
│   ├── test_tls.py              # TLS connections and cert handling (3 tests)
│   ├── test_multiplex.py        # Single-port engine multiplexing (4 tests)
│   ├── test_session_mgmt.py     # Session keepalive and warm reattach (3 tests)
│   └── test_throttler_live.py   # Output throttling with real timing (3 tests)
│
├── e2e/                         # End-to-end tests
│   ├── test_uci_protocol.py     # Full UCI command/response exchange (9 tests)
│   ├── test_reconnect.py        # Disconnect/reconnect behavior (3 tests)
│   ├── test_relay_e2e.py        # Relay server register/pair/passthrough (4 tests)
│   ├── test_multi_client.py     # Multiple simultaneous clients (3 tests)
│   └── test_engine_validation.py # Validate installed UCI engines (4 tests per engine)
│
├── stress/                      # Load and stability tests
│   ├── test_concurrent.py       # Many simultaneous clients (3 tests)
│   ├── test_long_running.py     # Extended session stability (2 tests)
│   └── test_throughput.py       # Command throughput and throttling (3 tests)
│
├── error/                       # Error handling and recovery
│   ├── test_engine_crash.py     # Engine crash/hang during session (3 tests)
│   ├── test_network_errors.py   # Connection errors, trust, rejection (5 tests)
│   └── test_malformed_input.py  # Invalid/oversized/binary input (4 tests)
│
└── android/                     # Android emulator tests
    └── test_emulator_engines.py # Validate bundled engines on emulator (29 tests)
                                 #   - UCI handshake (3 engines)
                                 #   - isready/readyok (3 engines)
                                 #   - Move calculation + bestmove (3 engines)
                                 #   - FEN positions + move sequences (3 engines)
                                 #   - UCI options (Hash, Threads) (3 engines)
                                 #   - APK build, install, app launch
                                 #   - Instrumented androidTest runner
```

## Direct pytest usage (legacy suites)

```bash
# Install dependencies
pip install -r qa/requirements.txt

# Run server protocol categories explicitly
cd /var/opt/CHESS/qa
python3 -m pytest integration/ e2e/ error/ stress/ -v

# Run specific test category
python3 -m pytest integration/ -v
python3 -m pytest e2e/ -v
python3 -m pytest stress/ -v
python3 -m pytest error/ -v

# Require formerly expected failures to pass too
python3 -m pytest integration/ e2e/ error/ stress/ --runxfail -v -m "not slow"

# Run only TLS tests
python3 -m pytest -v -m tls

# Run only relay tests
python3 -m pytest -v -m relay
```

## Engine Validation

The `e2e/test_engine_validation.py` module auto-discovers installed UCI engines and validates each one:

```bash
# Install an engine (e.g., stockfish)
apt install stockfish

# Run engine validation
python3 -m pytest e2e/test_engine_validation.py -v

# Or point to a custom engine directory
ENGINE_VALIDATION_DIR=/path/to/engines python3 -m pytest e2e/test_engine_validation.py -v
```

Each discovered engine is tested for:
- UCI handshake (uci -> id name + uciok)
- Readiness (isready -> readyok)
- Move calculation (position + go depth 5 -> bestmove)
- Clean shutdown (quit -> process exit)

Engines are discovered from:
1. System PATH (stockfish, lc0, komodo, etc.)
2. `chess-uci-server/deploy/linux/engines/` directory
3. Custom directory via `ENGINE_VALIDATION_DIR` environment variable

## Android Emulator Tests

Tests that push bundled engine binaries (Stockfish 19, Rodent IV, Patricia) to the Android emulator and validate them via adb shell:

```bash
# Run all Android engine tests (requires running emulator)
python3 -m pytest android/ -v -k "not APK and not Instrumented and not unit"

# Run including APK build/install tests (slow)
python3 -m pytest android/ -v

# Run only Stockfish tests
python3 -m pytest android/ -v -k "Stockfish"
```

Each engine is validated for:
- UCI handshake (uci -> id name + uciok)
- Readiness (isready -> readyok)
- Move calculation from starting position (go depth 5 -> bestmove)
- FEN position processing (Sicilian Defense)
- Position with move history (Ruy Lopez)
- UCI option acceptance (Hash, Threads -> readyok)

Additional APK tests (marked `slow`):
- Build debug APK via Gradle
- Install APK on emulator
- Launch DroidFish activity
- Run JVM unit tests
- Run instrumented androidTest suite

## Test Categories

| Category | Tests | What it covers |
|----------|-------|----------------|
| **Integration** | 25 | Server components over real TCP sockets |
| **E2E** | 19+ | Full protocol exchange through the server |
| **Stress** | 8 | Concurrency, sustained load, throughput |
| **Error** | 12 | Crashes, network errors, malformed input |
| **Android** | 29 | Emulator engine validation, APK build/install |
| **Total** | 93+ | (engine validation adds 4 per discovered engine) |

## Test Markers

- `slow` — Tests that take >5 seconds (session expiry waits, etc.)
- `tls` — Tests requiring TLS certificate handling
- `relay` — Tests that start a relay server
- `engine` — Tests that validate real UCI engine binaries
- `android` — Tests requiring an Android emulator

## Mock Engine

The mock engine (`fixtures/mock_engine.py`) is a minimal UCI-compliant engine that supports:
- `uci` → responds with id, options, uciok
- `isready` → readyok
- `go depth N` → info lines + bestmove e2e4
- `stop` → bestmove e2e4
- `quit` → clean exit

Special modes for error testing:
- `--hang` — Never sends uciok (timeout testing)
- `--crash` — Exits immediately on uci (crash testing)
- `--slow N` — Delays N seconds before each response

## Known Limitations

- **Historic xfails**: Some inherited warm-reattach tests still carry non-strict `xfail` annotations. The capability runner uses `--runxfail` so they must actually pass. The real-engine suite also verifies reuse of the same engine PID after a prior search.
- **Engine validation**: Skipped if no UCI engines are installed on the system.
- **Startup time**: Server startup includes a WAN IP lookup (up to 9s) which affects test speed. Tests allow up to 30s for server readiness.

The historical [complete QA record](../docs/archive/qa-complete-2026-12-05.md) preserves the original Rodent and board-accessibility failures. [Current status](../docs/development/current-status.md) records the subsequent fixes, fresh acceptance and remaining qualification gaps.
