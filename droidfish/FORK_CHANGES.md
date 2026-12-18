# DroidFish Fork — Changes from Upstream

**Upstream**: [peterosterlund2/droidfish](https://github.com/peterosterlund2/droidfish)
**Original Author**: Peter Osterlund
**License**: GPL-3.0 (unchanged)

This document lists all modifications made in this fork relative to the upstream DroidFish project.

---

## Published as Pawncraft (December 2026)

The fork is distributed under its own name so it is not mistaken for Peter
Österlund's DroidFish, which is still listed on Google Play.

- **Name and ID:** the app is called *Pawncraft*, application ID `app.pawncraft`,
  version 1.0. It installs alongside DroidFish (and alongside the earlier
  `org.petero.droidfish.custom` builds of this fork). The Java packages stay
  `org.petero.droidfish`.
- **Icon:** an ivory pawn on a gold base on dark green (adaptive, with a
  monochrome layer for themed icons; legacy PNGs; `store/icon-512.png` for the
  store listing).
- **Credit and source:** About names DroidFish and Peter Österlund in every
  language, and its source link points to this repository, the source of the
  version users run, as the GPL requires.
- **Unchanged on purpose:** the storage folder is still `DroidFish/` (pgn, book,
  uci, …), so files from a DroidFish installation can be reused.
- **Fixed on the way:** About looked up the version of `org.petero.droidfish`
  instead of the running app, so the version number never appeared.


## Play screen, game editing, book chooser and files (December 2026)

The Android review series (issues #29 to #45), merged in one step.

- **Top row:** White's clock opens the main menu, Black's clock the game actions,
  and the button between them shows the game mode and opens the list of modes
  (`BoardMenus`, `modeButton`). The `M` button below the board is gone.
- **Buttons below the board:** *Quick Play* comes first (`PlayToolbar`). On a narrow
  screen or with large text the three configurable buttons fold into one. In a low
  window with large text the clocks take the full width above the board
  (`PlayLandscapeLayout`).
- **New Game** asks for the mode (the current one, *Two Players*, *Play White*,
  *Play Black*) and shows the clock the game will use.
- **Edit Game** is in both menus, on Ctrl+E and on a long press of the move list
  (`GameEditDialog`). It names the move it works on. Comments have an annotation
  field (`!`, `?`, `!?` or `$14`) that is checked on Save. *Delete Move and Replies*
  and, at the start, *Delete All Moves* ask first; they replace *Truncate Game Tree*.
- **Move list:** arrow keys, Home and End browse the moves, Enter or Space plays the
  position; TalkBack reads each move with its comments, annotation and variation
  (`MoveListAccessibility`). *Edit Board* and its piece palette work with TalkBack
  and a keyboard.
- **Opening book:** *Select Opening Book* is one list, *Book for play* (`BookChooser`),
  with *ECO openings*, *No book*, installed `.bin`/`.abk` books and *Import*. A PGN or
  `.db` import is for study until it is chosen for play; a book that has gone missing
  is reported and falls back to the bundled book, or to the engine with *Use only the
  selected book*. The explorer opens at the position on the board, and its second
  button reads *Active book* or *Use for play*.
- **PGN files:** *Export PGN file…* copies a whole file out of the app. Saving stages
  the change, refuses a game list that has changed meanwhile, and offers *Save a copy*
  under a new name when a save fails. Exports never overwrite a file with content.
- **Clocks and recovery:** the thinking time of an unfinished move is saved, a paused
  or untimed game is rebuilt with stopped clocks, and the latest paused game is
  recovered when Android has dropped the task.
- **Tests on Android 5 to 11:** the series was qualified on Android 14 and 16. Nine of
  its device tests failed on older versions for reasons in the tests (layouts measured
  outside a window on Android 5, the on-screen keyboard over dialog buttons, 200 % text
  that those versions do not offer). They now run on Android 5, 8, 11 and 16. One limit
  is recorded: Opening Explorer column titles shrink to fit only from Android 8, so on
  Android 5 to 7 a long title can wrap at the largest text size.

Two follow-ups to pairing went in with it:

- **No retries after a refusal that needs the user:** a rejected token, a changed
  certificate, a missing engine or an address the server does not accept is reported
  once. The search is no longer restarted three times with the same result
  (`UCIEngine.failedForGood()`). A server that does not accept the device's address
  counts every attempt and can block the address after five, so the retries used up
  four of them.
- **Pairing again says what it did:** "Updated 1 engine that was paired before"
  instead of "Added 1 engine(s)" (`NetworkEngineImport.install(..., replaced)`).

The user guide, the About page, the welcome tip and the screenshots describe this
screen. The 13 translated About pages link the Pawncraft guide and manual instead of
the upstream DroidFish manual.


## Platform, storage and training (December 2026)

- **Android 16 target:** compile/target SDK 36 (Google Play has required it since
  31 August 2026), Android Gradle Plugin 8.13.2, Gradle 8.14.3, NDK r28.
  Every 64-bit engine is linked with 16 KB page alignment (required for Play
  updates from 1 February 2027); `qa/inspect_apk.py --require-16k` checks it.
- **Edge-to-edge:** Android 15+ draws apps behind the system bars. Every screen
  is padded by the system bar, cutout and keyboard insets (`SystemBarInsets`);
  full-screen mode uses the insets controller.
- **Predictive back:** the board editor, engine options and drawers handle back
  through callbacks (Android 16 targets no longer receive the back key).
- **No storage permission needed:** the `DroidFish` folder lives in app storage
  unless all-files access is granted from *File > Use shared DroidFish folder*.
  *File > Import files* copies picked PGN/EPD/book/tablebase/engine files into
  place; *File > Export game* writes a PGN anywhere. The `play` build type
  removes the all-files permission for Google Play.
- **Notifications:** the background CPU-usage warning now requests Android 13's
  notification permission (it was silently dropped before).
- **Gambit style** book setting: Normal, Prefer gambits (75% of the choice),
  Gambits only, Avoid gambits. Hint percentages show the same probabilities.
- **Repertoire training:** quizzes the user on the imported repertoire with
  Leitner-box spaced repetition; prepared mistakes are never accepted answers.
- **Thermal-aware analysis:** infinite analysis pauses at severe overheating
  and resumes when cool (Android 10+, setting *Pause analysis when hot*).
- **Stockfish network read from the APK:** the 98.5 MB network is stored
  uncompressed and Stockfish reads it in place (`EvalFile` = APK path, offset and
  length; a small patch to its loader). The extracted copy, and the copy step at
  first engine start, are gone: about 80 MB less on the device for an 18 MB
  larger download. A copy made by an earlier version is deleted.
- **Smaller DroidFish.java:** the CPU-usage notification (`CpuUsageWarning`) and
  thermal listener (`ThermalMonitor`) moved to their own classes, then the
  network engine file logic (`NetworkEngineFiles`: listing, grouping by server,
  associated files, new names, reserved names), with JVM and dialog tests.
- **Analysis display fix:** lines from a superseded search no longer replace the
  current search's info, which could leave the screen on an older line.
- **Release workflow:** signed (when secrets exist) universal and per-ABI APKs
  plus a Play app bundle, verified by `qa/inspect_release.py`.
- **QA:** emulator matrix tool (`qa/android/emulators.py`, API 21 to 36 and a
  16 KB page-size image), CI emulator workflow, Syzygy fixture for the DTZ test,
  lint gate for API-level crashes, and minSdk-safe instrumentation tests.
  `qa/android/arm_engines.py` runs the shipped ARM engines under the emulator's
  ARM translation (UCI handshake, search, stop, quit, end of input), also in CI.
  UI tests wait for window focus, dialogs and late taps (`TestWindows`), and
  each former intermittent failure was reproduced under load and explained.

## Current follow-up

The play board exposes 64 virtual square nodes, square/piece labels, selection and legal destinations. TalkBack and keyboard actions use the same controller path as taps, with move/capture/check/mate announcements. Regression tests cover both board orientations, legality, final animation frames and mate-analysis display. See [current verification](../docs/development/current-status.md) for executed scope and remaining device gates.

Server follow-up `7bca1fc` wakes idle SIGTERM shutdown through the event-loop wakeup pipe and recovers stale container PID files; another live owner is refused with a nonzero exit. Real CLI regressions and Compose qualification are recorded under [issue #4](https://github.com/vidar808/Droidfish_fork/issues/4).

QA now compares hydrated Git LFS model bytes with their committed payload OID and includes documented Compose restart/recreation with persistent configuration/data. GitHub Issues and [the contribution workflow](../CONTRIBUTING.md) are the public work and commit history.

## Offline Opening Explorer

- **Current selection:** one bundled SQLite book is the gameplay default.
  Legacy Internal Book selections migrate automatically; explicit user-book,
  ECO and No Book choices are retained. The old InternalBook class, book.bin
  asset and Gradle buildBook task are removed.
- A selected imported or Polyglot/CTG/ABK user book supplies moves first, followed
  by bundled moves and then engine search. No Book suppresses all fallbacks.
  Imported books can be activated with Use for play; successful replacements
  invalidate their gameplay cache. Online gameplay requires explicit selection.
- The explorer opens on Local without a token or network request. Optional
  Lichess sources remain selectable.
- A 2.45 MB SQLite starter retains all 4,107 curated lines and adds per-move
  results from 5,506 qualifying January 2025 broadcast records. Its assets add
  about 0.79 MB compressed to the APK, plus a private database copy on device.
- PGN and prepared-book import use the document picker and publish only a
  validated complete book. Failed/cancelled imports preserve the previous book.
- The bundled book is shared by computer play, hints and the explorer. Imported
  books support both study and computer play.
- Position/move-path restoration after screen recreation is verified. Graph
  visualization is deferred; this delivers the native explorer first.
- Cold local gameplay queries use the background book-request/resume path,
  preventing premature internal-book fallback; turn cancellation suppresses
  stale moves. The initial seven Android checks did not cover that race.
- Returning from the explorer applies the selected book to the game immediately;
  changed book settings restart pending search. Main-activity migration and
  pause/resume behavior are covered by an Android acceptance check.
- **Bring-your-own-book (December 2026):**
  - PGN import now reads repertoire files: unfinished lines (`*`) and RAV
    variations become book moves (weighted by how many imported lines use them;
    finished games still count as results). Moves annotated `?`, `??`, `?!` or
    `$2/$4/$6` stay visible in the explorer but are never played. An illegal move
    inside a variation drops only that variation. The project's own
    `enhanced-eco.pgn` now imports (4,107 lines; it was rejected before).
  - Import also accepts Polyglot `.bin` and Arena `.abk` books: copied into
    app-private storage (`files/user-books/`, no all-files permission needed) and
    selected for play. CTG (three files) still goes in `DroidFish/book`.
    Select opening book lists these books and has an **Import book file…** entry.
  - New setting **Use only the selected book** (`bookUserOnly`): no bundled
    fallback; the engine thinks when the user's book has no move.
  - "Prefer main lines" / "Tournament mode" are labelled as CTG-only (only CTG
    books carry those flags).
  - Bundled book rebuilt with a fixed dubious-tag rule: when curated lines share a
    move, the most favourable tag wins (mainline > sideline > unrated > dubious).
    Before, 14 shared moves such as 1.e4, 1…e5, 2.Nf3 inherited "dubious" from
    joke lines. Only those 14 rows changed; the rebuild is reproducible.
- Validation: 83 JVM tests, five compiler regressions and 19 Android 34
  emulator checks pass; the emulator had no active network. Existing native
  binaries were reused. See [implementation details and receipts](../docs/reference/opening-book.md#offline-opening-explorer).
  After the bring-your-own-book work: 89 JVM tests and 23 Android 34 emulator
  checks (book suite plus bundled engines) pass.

## Build System

- **Gradle**: Updated to 8.14.3 / AGP 8.13.2
- **Target/Compile SDK**: 36 (was 33)
- **NDK**: 28.2.13676358
- **Version**: `1.0` (Pawncraft; the first GitHub release was `1.90-custom`)
- **Application ID**: `app.pawncraft` (was `org.petero.droidfish.custom`)
- **Dependency added**: ZXing QR scanner (`com.journeyapps:zxing-android-embedded:4.3.0`)
- **Dependency added**: AndroidX Lifecycle ViewModel (`lifecycle-viewmodel:2.6.2`)
- **Data binding**: Enabled
- **New Gradle task**: `copyToJniLibs` copies engine binaries as `lib*.so` to `build/generated/engineJniLibs/` (the jniLibs source dir) so Android extracts them to `nativeLibraryDir` (which has execute permission on Android 10+)

## Engines

### Stockfish 19
- Updated from upstream's bundled version to Stockfish 19 (unmodified upstream `sf_19` sources)
- Single NNUE network `nn-1a298aa575a0.nnue` (SF16-18 used a big + small pair; `EvalFileSmall` is gone)
- Android.mk updated: `-DUSE_NEON=8` for proper ARM NEON support
- NEON dotprod instructions enabled for ARMv8.2+

### Rodent IV (new)
- Full source in `src/main/cpp/rodent/` (~30 source files)
- Compiled with C++14, O3, LTO, ARM NEON
- Configurable personality engine with UCI support
- Fork patches on top of upstream:
  - On Android the engine takes its folder from `RODENT4HOME` (`rodenthome.cpp`). Upstream looks only in
    `/sdcard/Rodent4`, which an app cannot read, so the styles and Rodent's books that the app unpacks were
    never found: no style could be loaded. The styles are now offered as the `Personality` list
  - `Personality` set to `---` restores the normal weights (`uci_options.cpp`)
- `basic.ini` (the list of styles) is refreshed from the assets at every start; the style guide in the
  options screen opens from the `Personality` list

### Patricia 5.1 (new)
- Full source in `src/main/cpp/patricia/` (upstream tag `5.1`)
- Compiled with C++20
- Includes Fathom tablebase library (`fathom/src/tbprobe.c`)
- Fork patches on top of upstream:
  - `go infinite` waits for `stop` before sending `bestmove` (UCI compliance for analysis)
  - `XtremeEAS` UCI option: pins the Sacrifice net for the whole search
  - 32-bit `__int128` fallback in `hash_to_idx()` for armeabi-v7a
  - `std::assume_aligned` fallback (NDK r25 libc++ lacks it)
  - INCBIN net paths relative to the ndk-build root

### CuckooChess (removed)
- Built-in Java engine removed entirely
- All references cleaned up

## New Java Files (9 files)

### UI & Architecture
| File | Purpose |
|------|---------|
| `GameViewModel.java` | MVVM lifecycle persistence — holds DroidChessController across config changes |
| `QuickPlayDialog.java` | One-tap game setup: strength controls from engine-advertised capabilities, time control presets, color selection |

### Lichess Opening Explorer
| File | Purpose |
|------|---------|
| `OpeningExplorerActivity.java` | Dedicated activity for Lichess Opening Explorer |
| `LichessExplorerBook.java` | Lichess API client with LRU cache (128 entries, 5-min TTL) and rate limiting |
| `ChessBoardExplorer.java` | Interactive board with tap-to-move for explorer |
| `ExplorerMoveAdapter.java` | ListView adapter showing move stats (win/draw/loss) |
| `WDLBarView.java` | Win/Draw/Loss percentage bar (Lichess dark theme style) |

### Network Engine Enhancements
| File | Purpose |
|------|---------|
| `NetworkDiscovery.java` | NsdManager-based mDNS discovery for `_chess-uci._tcp` services |
| `NetworkFileLogger.java` | Network engine debug logging utility |

## Modified Java Files

### NetworkEngine.java
Major extension of the upstream network engine:
- **TLS encryption**: Optional SSL socket wrapping with certificate fingerprint validation
- **Token authentication**: `AUTH_REQUIRED` / `AUTH` / `AUTH_OK` handshake
- **PSK authentication**: Alternative pre-shared key method
- **Engine selection**: `ENGINE_LIST` / `SELECT_ENGINE` for single-port servers
- **Relay support**: Connect through relay server for NAT traversal
- **Smart connection**: mDNS (1.5s) -> LAN (2s) -> Tailscale (4s) -> UPnP (5s) -> relay (10s), with initial fallback/retries
- **Connection retries**: Exponential backoff, up to 5 attempts on the initial connection (no mid-session reconnect yet)
- **15-line NETE config**: Extended from 5-line (name, host, port, tls, token, fingerprint, auth_method, psk, relay_host, relay_port, relay_session, external_host, mdns_name, selected_engine, tailscale_host)

### NetworkEngineConfig.java
- QR code scanning button (ZXing integration)
- mDNS discovery button ("Find Servers")
- Fetch Engines button for single-port mode
- `.chessuci` connection file import (`handleChessUciImport`)
- Extended config fields for TLS, auth, relay, engine selection

### DroidFish.java (main activity)
- Quick Play dialog integration
- Opening Explorer launch
- GameViewModel integration for state persistence
- `.chessuci` intent handling
- Replaced 6-step TourGuide overlay with a simple welcome dialog pointing to About/manual

### PGNFile.java
- Migrated to Storage Access Framework (SAF)
- Supports `content://` URIs for Android 11+ compatibility

### AndroidManifest.xml
- `MANAGE_EXTERNAL_STORAGE` permission (Android 11+)
- `OpeningExplorerActivity` registration
- `.chessuci` file association (intent filter)
- Camera permission for QR scanning

## New Layout Resources

| File | Purpose |
|------|---------|
| `activity_opening_explorer.xml` | Opening Explorer activity layout |
| `explorer_move_row.xml` | Move statistics row in explorer list |
| `quick_play_dialog.xml` | Quick Play dialog layout |

## Documentation

- **[`docs/README.md`](../docs/README.md)**: documentation home, by what the reader wants to do
- **`docs/guide/`**: user guide by task (getting started, playing, analysis, openings, games and files,
  engines, an engine on your computer, accessibility, problems and answers)
- **`docs/reference/manual.md`** and **`manual.pdf`**: the full manual, by screen (from the DroidFish manual,
  updated for this fork)
- **`docs/reference/`**, **`docs/development/`**, **`docs/archive/`**: reference pages, notes for developers,
  and finished reports
- The About page and the welcome tip in the app point to the user guide and say how to start a game
- `qa/system/test_docs.py` fails when a link in the documentation leads nowhere

## Bug Fixes

### LichessExplorerBook Executor Crash
- `LichessExplorerBook` held a `final ExecutorService` that was permanently killed on `onDestroy()` via `shutdownNow()`
- Since `DroidBook` is a singleton, the dead executor persisted across activity recreations
- `fetchAsync()` would crash with `RejectedExecutionException` on next activity start
- **Fix:** Executor is now lazily recreated via `getExecutor()` if it was shut down

### Opening Book Defaults
- `bookFile` preference defaulted to empty string (no book selected on fresh install)
- `bookHints` preference defaulted to `false` (no book arrows on fresh install)
- **Fix:** Defaults changed to `"internal:"` and `true` respectively

### Lichess Explorer Empty Results
- `formatExplorerHtml()` displayed "Explorer" header even with no data, preventing local book info from showing
- Failed API requests cached for full 5 minutes
- **Fix:** Return empty string for empty results; added 30-second TTL for failed fetches

### Lichess Fallback in getAllBookMoves
- `getAllBookMoves()` (used for arrows/hints) had no fallback to local book when Lichess returned null
- **Fix:** Added fallback logic matching what `getBookMove()` already had

### Lichess Blocking Path Repeated Timeouts
- `getBookEntriesBlocking()` (used by engine for computer play) only cached successful Lichess fetches
- On timeout, offline, or rate limiting, the same position paid the full 5s network penalty every time before falling back to local book
- The async path already had negative-result caching, but the blocking path did not
- **Fix:** Cache failed/null results as empty `ExplorerResult` with 30s TTL, matching the async path pattern

### Welcome Dialog Cancel Behavior
- The replacement welcome dialog only cleared the `guideShowOnStart` flag on the positive button
- If the user backed out or tapped outside, the dialog returned on every launch
- **Fix:** Added `setOnCancelListener` to also clear the flag on dismiss

## Reliability, Security and Remote-Play Fixes (December 2026)

### Analysis and gameplay
- **Analysis froze when a mate was found**: the UI throttle dropped the last engine update (engines go quiet after reporting mate). A trailing flush now always delivers the latest PV
- **Engine loss recovery**: if an engine dies or a network connection drops mid-search, the search restarts automatically (1 s / 2 s / 4 s, at most 3 per 2 minutes) with full move history, saved options and current clock times (`DroidComputerPlayer.engineLost()`, `RetryBudget`)
- **Chess clocks use a monotonic clock** (`GameClock`, `elapsedRealtime()`): changing the phone's time no longer changes chess time or stalls the analysis display
- **Quick Play**: complete new-game transaction; strength slider uses the selected engine's real `UCI_Elo` range (hidden for engines without one, e.g. Patricia), requests are clamped to the engine range; labels localizable; last color/strength/time remembered
- **Patricia**: `UCI_LimitStrength` no longer switches on Chess960
- **Rodent IV crash fixed**: the search thread was started with a lambda that captured the position pointer by reference (`[&]` in `cEngine::StartThinkThread`, `rodent.h`); the thread read it after the function returned, so the first search could crash with SIGSEGV depending on timing. Now captured by value. Verified with AddressSanitizer (stack-use-after-return before, clean after, 1/2/4 threads)
- **Rodent IV crash on end of input fixed**: when its input closed during a search, the timer thread called `exit()`, whose global destructors joined a search thread the main thread was already joining (`thread::join failed`, then abort or SIGSEGV). End of input during a search now takes the same safe path as `quit`. On the API 34 emulator (arm64 via ARM translation, and x86_64): 10/10 crashes before, 0/10 after; normal first searches pass 10/10 on both
- **Mate-analysis display regression test**: `MateAnalysisDisplayTest` analyses K+Q vs K and checks that the screen ends on the controller's final mate line (passes with the trailing flush; fails with it disabled, stuck one depth behind)
- **LocalPipe**: closing the pipe wakes a writer blocked on a full pipe

### Network engines
- **TLS requires a pinned certificate**: unpinned TLS connections are refused. The connection test shows the server fingerprint and asks before trusting it; a changed certificate shows old and new fingerprints. No token is sent before trust
- Relay session IDs are no longer logged; connect-phase deadlines; mDNS discovery fixes; end-to-end TLS through the relay (`TLS_READY`)
- **Tailscale**: new optional *Tailscale host* (NETE line 15), filled from QR codes and connection files; tried after the LAN host. Host names are tried at every resolved address (IPv4 first)

### Opening explorer and data
- **Lichess Player database**: sends the required `color` (new *Player Color* setting), reads the NDJSON stream, caches per player and color, uses `explorer.lichess.org`
- Explorer lookups have a whole-operation deadline and never block the UI thread
- **PGN save to content:// URIs** appends instead of truncate-and-rewrite and reports success only after a complete write

### Build
- `copyToJniLibs` writes engine libraries to `build/generated/engineJniLibs` (not `src/`) and fails the build if an expected engine binary is missing
- `buildEco` declares its inputs and outputs (incremental, rebuilt when `eco.pgn` changes; `buildBook` was removed with the binary internal book)
- GitHub Actions workflow `build-droidfish.yml` (contributed by Elcantante80): manually triggered debug APK build (JDK 17, SDK 34, NDK 25.1), APK uploaded as a 7-day artifact

## Code Cleanup

### Dead Code Removal
- **InternalStockFish.java**: Removed `readCheckSum()`, `writeCheckSum()`, and `computeAssetsCheckSum()` — leftover from the old asset-extraction approach, unused since engines now load from `nativeLibraryDir`
- Removed unused imports (`DataInputStream`, `DataOutputStream`, `FileInputStream`, `MessageDigest`, `NoSuchAlgorithmException`)

### Build System Cleanup
- **Removed `copyToAssets` Gradle task**: Engine binaries were being copied to both `src/main/assets/` and `src/main/jniLibs/`. Since runtime loads engines from `nativeLibraryDir` (jniLibs), the assets copy was dead weight adding ~30MB to the APK
- **Removed stale engine binaries**: Deleted 15 generated engine binaries left in `src/main/assets/` from previous builds (stockfish, stockfish_nosimd, rodent4, patricia across 4 ABIs)
- **Updated `.gitignore`**: Added patterns for stale asset engine binaries to prevent future accumulation

### Unit Test Fix
- **`LichessExplorerBookTest.testFormatExplorerHtmlEmptyOpening`**: Updated assertion to match current implementation — `formatExplorerHtml()` now returns `""` for empty results, not `"<b>Explorer</b>"`

## QA Test Suite

Comprehensive Espresso UI test suite in `DroidFishApp/src/androidTest/java/org/petero/droidfish/ui/`:

| Test Class | Tests | Coverage |
|-----------|-------|----------|
| `MainActivityLaunchTest` | 7 | Activity launch, board/buttons/status visibility |
| `ChessBoardInteractionTest` | 4 | Touch moves, undo/redo, multi-move sequences |
| `GameModeTest` | 6 | All game mode switching |
| `OpeningBookDisplayTest` | 4 | Book info, ECO names, analysis mode |
| `EngineAnalysisTest` | 4 | Engine output, mode switching |
| `SettingsNavigationTest` | 5 | Drawer menu, settings, new game, explorer |
| `ScreenshotCaptureTest` | 5 | Visual regression screenshots |

**Supporting infrastructure:**
- `BoardTestUtils.java` — Chess square tap helper for Espresso
- `DisableTourGuideRule.java` — Disables first-launch tour guide for tests
- `qa/run_tests.sh` — Full test runner (emulator setup, build, test, screenshots)
- `qa/visual_diff.py` — Screenshot comparison with configurable threshold
- `qa/capture_and_validate.sh` — Pull and compare device screenshots

## What's Unchanged

- Core chess logic (game tree, move generation, PGN parsing, FEN handling)
- Board rendering and piece graphics
- Opening book support (Polyglot, CTG, ABK)
- Endgame tablebase support (Syzygy, Gaviota)
- Analysis mode and Multi-PV display
- Board editor
- ECO classification
- Localization (15+ languages, original strings preserved)
- ~~EngineServer module~~ (removed — replaced by chess-uci-server)
- GPL-3.0 license
