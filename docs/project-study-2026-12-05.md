# DroidFish fork project study

> **Historical evidence:** This report describes its named source snapshot. Later fixes and current acceptance are recorded in [current project status](current-status.md). Its original failures and test counts remain unchanged. Public work is tracked in [GitHub Issues](https://github.com/vidar808/Droidfish_fork/issues).

**Status: completed source and bounded executable study.** Reviewed on 5 December 2026 UTC. Main subject: [vidar808/Droidfish_fork](https://github.com/vidar808/Droidfish_fork), checked out at `/var/opt/CHESS`. Other chess projects on the machine are excluded.

**Subsequent work:** [QA system and operational validation](qa-validation-2026-12-05.md) adds reusable gameplay, Android, real-engine server/relay and deployment checks. That later report records its own source/artifact evidence and changes; the historical study and frozen snapshots below retain their original scope.

## Overall assessment

This fork is a capable Android chess workbench. Its strongest assets are the inherited chess model and variation tree, several local engines, extensive analysis controls, opening books, tablebases, PGN handling, and a substantial Python server test suite. It offers considerable value to an experienced player who already understands chess software.

The baseline review found weaknesses in the connections between those capabilities: Quick Play startup, remote transport security, server limits/session isolation, opening-service contracts, and packaging identity. Concurrent source repairs address several of the first three areas; the closing disposition below separates those repairs from remaining defects and qualification work.

The next development effort should make **starting a game, trusting its settings, finishing it, and recovering it** dependable. A server dashboard, tournament system, or additional engine would add less immediate value than repairing these paths.

This is an engineering and product study, not a certification of every native engine, an Android release qualification, or a human usability experiment. Confirmed behavior, source findings, risks, and proposals are distinguished below.

## Concurrent changes and closing disposition

**The 32 entries are a retained baseline findings register, not 32 unresolved defects in the closing tree.** Another process changed product source while the study was being written. The original seven server diagnostics were independently replayed against the frozen committed baseline and reproduced exactly. Later source changes were frozen separately before review, rather than silently inheriting the earlier test results.

The closing snapshot contains source repairs for **G01, G02, N01, N05, N06, N07, and N08**. G04, O02, N02, N03, T01, and M01 are partly addressed; N09's wording is improved while actual mid-session recovery remains open. Remaining entries retain their stated defect, risk, qualification, or proposal status. In particular, revised authentication logging no longer exposes token text, but the full relay session ID still appears in a client strategy log.

The frozen closing server unit suite passes **272 tests with 19 warnings**. Android/device acceptance and the selected socket integration suite were **not rerun on that closing source**. A source repair is not a deployed or fully qualified fix. [Closing review and complete per-finding disposition](studies/2026-12-05/closing-review.md).

Historical diagnoses below describe the inspected baseline. Their closing-status notes determine what remains to do. Source links use retained committed files where available; overlay-specific references and the closing-review table use the separately frozen closing source. These are distinct source identities.

## Reading route

- For the product picture, read architecture, UX, gameplay, and opening study.
- For repair decisions, read the priority register and delivery sequence.
- For verification, use [the evidence guide](studies/2026-12-05/README.md), [source manifest](studies/2026-12-05/source-manifest.json), and [findings CSV](studies/2026-12-05/findings.csv).
- For a future release, use the acceptance matrix. Passing this study's checks alone does not qualify an APK.

## Scope and evidence

Local `origin` points to the linked repository. Local HEAD and remote `master` both resolved to **`0a22da7c98253d2e28731aa117c9f83f7da088d2`** during the study. The working tree contains pre-existing changes, including a Stockfish update, Patricia edits, GUI reattachment, and a trailing analysis-update flush. Those changes were inspected where relevant and left untouched. The untracked `book-library/` was also inspected as local project material.

The initial observations concern **the working tree over that commit**, not an assertion that local changes are published or qualified. The earlier manifest records 77 selected files at its capture time; it is not a snapshot of every file at the instant of every earlier read. The committed baseline and 79-file closing observation are now separately retained, with hashes and source bytes. A file being included means targeted inspection or a named data check, not a formal audit of every line.

| Area | Work performed | Boundary |
|---|---|---|
| Android UX and accessibility | Layout, input, navigation, setup, and lifecycle source review | No rendered-screen, TalkBack, or participant session |
| Chess rules and clocks | Actual Java rules compiled in isolation; three standard perft cases; two clock diagnostics | Resource-ID and `Pair` stubs only; no Android framework execution |
| Engines and personalities | Adapter, capability, UCI, architecture-selection, and selected native-source review | No fresh native build, engine match, rating calibration, or exhaustive search-code review |
| Opening books and Explorer | Local corpus validator; builder/reader/caller review; current official API comparison | No authenticated live Explorer request |
| Python server and relay | Existing unit tests, selected socket integration tests, and seven focused mocked diagnostics | Mock UCI engines; no public-server probing |
| Files, persistence, and privacy | PGN, preferences, network configuration, and state-restoration source review | No real user files modified |
| Build and distribution | Gradle, scripts, Docker, service configuration, and existing APK inventory | No clean APK or Docker build |
| Documentation and maintenance | Claims checked against code and current test results | No claim that every historical document is current |

### Executed results

| Check | Result | What it establishes |
|---|---|---|
| Initial server unit suite | **231 passed; 19 warnings** | Existing unit behavior on the initial inspected working source |
| Frozen closing server unit suite | **272 passed; 19 warnings** | Expanded unit coverage on the separately preserved changed source |
| Selected auth/TLS/multiplex/session/reconnect integration tests | **16 passed, 2 xfailed, 1 deselected; 2 warnings** | Selected real-socket protocol paths using mock engines; warm reconnection remains an expected failure |
| Starting-position perft, depth 4 | **197,281 nodes** | Tested move-generation count and restoration of FEN/hash |
| Kiwipete perft, depth 3 | **97,862 nodes** | Tested castling/check/pin-rich move-generation case |
| Standard rook/pawn endgame perft, depth 3 | **2,812 nodes** | Tested endgame/en-passant-sensitive case |
| Enhanced opening corpus | **4,107 entries; legal moves, valid metadata, no duplicate move sequences** | Local corpus integrity under the existing validator |
| Server diagnostics | Seven reproduced problematic behaviors; identical replay on the frozen committed baseline | Historical diagnoses; changed-source disposition is separate |
| Clock diagnostics | Period replenishment and wall-clock sensitivity reproduced | See G02 and G03 |

The unit warnings include incorrect asynchronous mocks. The integration warnings include transport cleanup after an event loop closes. These are useful test-quality findings; neither warning count alone proves a production failure. Runtime durations are execution records, not performance benchmarks.

## Architecture and responsibilities

```mermaid
flowchart LR
    UI[Android Activity, dialogs, custom board] --> CTRL[DroidChessController]
    CTRL --> GAME[Game, GameTree, Position, MoveGen, clocks]
    CTRL --> PLAYER[DroidComputerPlayer and UCI state machine]
    PLAYER --> LOCAL[Stockfish, Rodent, Patricia, external engines]
    PLAYER --> NET[NetworkEngine]
    NET --> DIRECT[TCP or TLS direct connection]
    NET --> RELAY[TCP relay connection]
    DIRECT --> SERVER[Python UCI server]
    RELAY --> SERVER
    SERVER --> PROC[Server-side UCI processes]
    CTRL --> BOOK[Local books and Lichess Explorer]
    GAME --> FILES[PGN, saved state, preferences]
```

The architecture already has useful separations. Chess legality belongs to the Java model; engine selection and protocol state belong to the UCI layer; the Python server brokers remote processes. The server is optional for local play. A network failure should never invalidate the local game tree.

The largest integration concentration is `DroidFish.java`, about **4,400 lines** during inspection (4,472 in the frozen closing source). It combines UI construction, lifecycle, files, permissions, engine configuration, network pairing, game setup, and presentation. The controller is another substantial coordinator; the Python server was **3,204 lines** at the first inspection (3,534 in the frozen closing source) and mixes configuration, authentication, transport, subprocess ownership, discovery, installation helpers, and CLI behavior.

Refactoring is justified at these boundaries, but a wholesale rewrite would put mature chess functionality at risk. First isolate the new-game transaction, connection lifecycle, and persistence results behind small interfaces, each covered by observable behavior checks. Extract UI and server modules incrementally after those contracts exist.

Sources: [main activity](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [controller](studies/2026-12-05/closing-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/DroidChessController.java), [engine coordinator](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/DroidComputerPlayer.java), [server](studies/2026-12-05/baseline-source/chess-uci-server/chess.py).

## UX, navigation, and accessibility

### What works well

The board remains the center of the application. Tap-based and drag-based input, undo/redo, variations, annotations, board flipping, configurable buttons, piece sets, and analysis display serve experienced users well. Several toolbar buttons have content descriptions. There is an existing guide and a larger-buttons preference; improvement should build on them.

The usability problem is how much prior knowledge the interface expects. Play, analysis, replay, engine options, book options, and remote configuration overlap in the same workspace. Long presses and customizable buttons give power users shortcuts, but hide useful actions from newcomers. The existing Quick Play feature is the right kind of simplification, provided it actually starts the requested game.

### G01 — Quick Play does not complete a consistent new-game transaction

**Closing status: source repair present; Android acceptance pending.** Closing source persists the mode, calls startGame(), and renames the former unlimited option to Time control from Settings. Retain the baseline finding; verify actual White/Black/reload behavior. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; confirmed source defect, Android UI reproduction still required.**

The timed branch calls `ctrl.newGame(...)` directly, omitting `ctrl.startGame()` and the activity's normal mode/preferences update. The ordinary `startNewGame()` performs those steps. The controller's `newGame()` creates the model and queues engine initialization; `startGame()` performs the compute/UI startup. Selecting Black is a particularly important reproduction because the engine must make the first move without another board interaction.

The **No time limit** branch calls `newGameMode(...)`, which changes mode on the existing game. It does not create a fresh game or establish an unlimited clock. Selecting the option midway through a game can therefore keep the position the user expected to replace.

Use one new-game operation accepting side, engine, strength mode, and clock configuration. Update persisted preferences and activity/controller state together, initialize the game, start it, refresh the title/board, and preserve the prior game according to its save policy. Unlimited play needs an explicit representation rather than a zero-time sentinel passed into a different workflow.

Acceptance: start White and Black games from Analysis, Two Players, and an existing played game; verify initial position, selected side, first engine move, displayed mode, clocks, reload behavior, and prior-game recovery. Repeat with No time limit.

Evidence: [`showQuickPlayDialog()` around line 3139](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [`newGameMode()` around 1942 and `startNewGame()` around 2521](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [controller `newGame()`/`startGame()`, 102–148](studies/2026-12-05/closing-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/DroidChessController.java).

### G04 — Difficulty setup must follow the selected engine

**Closing status: partly addressed; capability mismatch remains.** Closing Quick Play uses ctrl.setStrength(), but the slider still hardcodes 1320–3190 and does not derive an engine-specific range. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; confirmed capability mismatch.**

Quick Play hardcodes **1320–3190**, a Stockfish range, and writes `UCI_LimitStrength`/`UCI_Elo` without the capability check used by the ordinary strength dialog. Rodent advertises **800–2800**. Patricia advertises `Skill_Level` instead of a compatible Elo pair. Unsupported or out-of-range settings therefore cannot reliably deliver the difficulty Quick Play presents.

Reuse negotiated UCI capabilities. Show the selected engine and supported strength mode, derive its range dynamically, and explain when it cannot honor a requested setting. Preserve a convenient ordinary-play default and remember the user's last valid choice. A nominal UCI Elo setting should not be presented as a precise human rating for every engine, device, and time control.

Evidence: [QuickPlayDialog, 48–60 and 86–103](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/activities/QuickPlayDialog.java), [ordinary strength capability check](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [Rodent options](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/cpp/rodent/uci_options.cpp), [Patricia options](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/cpp/patricia/src/uci.h), [option range rejection](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/UCIOptions.java).

### U01 — Increase touch targets and expose board semantics

**Priority P2; source-level accessibility gap, device qualification pending.**

The ordinary toolbar uses **36 × 32 dp** controls, also set programmatically in `updateButtons()`. The larger-buttons preference depends on layout and enabled shortcuts; it does not establish a universal accessible target. Android recommends an interactive target of at least **48 × 48 dp**. Preserve compact icons if desired, while expanding their actual hit areas. [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/views/apps-views).

The custom board classes inspected do not expose an evident virtual accessibility tree for 64 squares. Speech output and toolbar descriptions are helpful but do not establish that a screen-reader user can inspect pieces and select a legal move. Add square/piece/selection/check descriptions and accessible move actions. Then exercise TalkBack, keyboard/D-pad navigation, promotion, board flip, and large font sizes on actual rendered screens.

Color-only gambit arrows and win/draw/loss percentages should also have text or shape equivalents. Check contrast against every supported board theme rather than assuming a color name is sufficient.

Evidence: [toolbar layout](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/res/layout/main.xml), [button sizing](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [custom board](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/view/ChessBoard.java), [play-board input](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/ChessBoardPlay.java).

### U02 — Localize and simplify the first-game experience

**Priority P2; improvement proposal supported by source.**

Quick Play embeds English time labels and the `ELO:` prefix in Java. Its rating always starts at the slider midpoint, **2255**, and the XML initially says `ELO: 2000`; verify that the initial label is refreshed when progress is unchanged. The dialog does not restore a previous selection or offer Random side.

Move user-visible strings into resources, initialize text explicitly, remember validated choices, and offer an engine-aware casual setup. Keep the existing analysis workspace available through an explicit task choice: **Play**, **Analyze**, or **Study openings**. This is a proposed navigation improvement, not a measured claim about user preference.

Evidence: [QuickPlayDialog](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/activities/QuickPlayDialog.java), [Quick Play layout](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/res/layout/quick_play_dialog.xml).

## Gameplay, rules, and clocks

### Strengths to preserve

The rules model separates position, move generation, game state, game tree, PGN, and time control. The three executed perft cases matched their standard counts, and make/unmake restored the original FEN and Zobrist hash. Existing instrumentation tests cover much more than these three probes, including positions, move generation, PGN, game trees, and clocks. Their existence should be distinguished from their execution in this study.

The search-ID mechanism is a valuable protection against stale engine results after navigation or a position change. Legal move checking and analysis variation support are established structural assets. No finding here justifies replacing this model with another rules library.

### G02 — Quick Play presets replenish the clock at move 60

**Closing status: source repair present; Android acceptance pending.** Closing Quick Play passes movesPerSession=0. The clock-class probe demonstrates why the former caller was wrong; period-based clock behavior itself remains legitimate. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced with actual Java clock code.**

Quick Play passes `movesPerSession=60` for presets labeled as ordinary Bullet, Blitz, Rapid, and Classical games. The clock implementation adds a new period when that move count is reached. In the probe, a player with **10,000 ms** before move 60 had **310,000 ms** afterward under the five-minute preset.

Use sudden-death semantics (`movesPerSession=0`) for whole-game presets, retaining explicitly named period-based controls separately. Verify 1+0, 5+0, and 15+10 across the move-60 boundary, save/resume, undo, and engine `go` parameters.

Evidence: [Quick Play time setup](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [TimeControl.moveMade()](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/TimeControl.java), [executed clock log](studies/2026-12-05/rules-clock.log).

### G03 — Chess clocks use adjustable wall time

**Priority P2; reproduced with actual Java clock code.**

Elapsed time is derived from `System.currentTimeMillis()` call sites and wall-time subtraction. The probe started a five-minute clock, moved its supplied wall time back 60 seconds, and observed **360,000 ms** remaining. Clock corrections can therefore change a running game's time budget.

Use Android's monotonic elapsed-time clock for durations and scheduling. Keep calendar time only for timestamps. Define background/pause behavior explicitly, and cover forward/backward wall-clock changes independently of legitimate game pauses.

Evidence: [clock arithmetic](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/TimeControl.java), [game clock callers](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/Game.java), [probe log](studies/2026-12-05/rules-clock.log).

### G05 — Patricia aliases strength limiting to Chess960

**Priority P2; confirmed source defect, engine execution pending.**

Patricia's `setoption` parser handles `UCI_LimitStrength` and `UCI_Chess960` in the same branch, assigning `thread_data.is_frc`. A directly supplied strength-limiting command can therefore change variant mode. The alias also exists in the committed baseline; it is not introduced solely by the current local edits.

Separate the option handlers and ignore unsupported options. Do not infer that ordinary DroidFish necessarily sends this command to Patricia: the GUI's capability filtering may reject it. Test the engine's raw UCI contract as well as GUI-mediated configuration.

Evidence: [Patricia parser, 249–261](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/cpp/patricia/src/uci.h).

### G06 — Define the rules supported by each game mode

**Priority P2; source-level rules-completeness gap.**

`GameTree.getGameState()` recognizes mate, stalemate, insufficient material, resignation, and recorded draw claims/agreement. It does not itself adjudicate automatic fivefold repetition, the 75-move draw, or flag fall; the inspected game-state enum has no timeout result. Claimable threefold/50-move support should not be confused with automatic draws. FIDE distinguishes those cases, with checkmate precedence for the 75-move rule. [FIDE rules, articles 9.2, 9.3, and 9.6](https://handbook.fide.com/chapter/e012023).

Make the intended casual-play rules explicit, then add missing adjudication where required. Preserve the freedom to explore beyond a result in Analysis/Edit modes. Test repetition with castling/en-passant rights, timeout and mating-material exceptions, and PGN termination round trips.

The Java castling generator also assumes orthodox king/rook origins. An engine advertising `UCI_Chess960` does not establish end-to-end Chess960 gameplay in this GUI. Either qualify variant support across setup, legality, castling notation, engine commands, and PGN, or clearly limit the exposed variant options.

Evidence: [game-state decision](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/GameTree.java), [game-state enum](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/Game.java), [orthodox castling generation](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/MoveGen.java).

## Engines, personalities, and analysis

Stockfish, Rodent, Patricia, network engines, and configurable external packages offer useful breadth. Rodent personalities and Patricia aggression provide options beyond maximum-strength analysis. The Lc0/Maia package manifest is a useful extension mechanism with explicit weights and a one-node search override; it is not evidence that those optional binaries/models are installed or calibrated on a user's device.

Treat engine identity as a user-facing contract: version, model, active personality, strength mode, available options, and runtime route. Preserve analysis at full strength even when casual play is limited, and explain that switching engine can change the meaning or availability of a difficulty control. Character names are descriptions of settings, not proof of resemblance to the named human player.

The local Stockfish adapter now names a single network and describes Stockfish 19, while the published project material and QA engine label still identify Stockfish 18. This is an **in-progress version transition**, not proof of a bad upgrade. It needs a complete source/model/build/test update, including fallback binaries and an actual APK receipt, before the documentation can describe a released version consistently.

### A01 — Preserve the analysis fixes and measure the full UI path

**Priority P2; performance qualification and maintenance work.**

The board uses Choreographer, and engine display updates are coalesced. The current overlay adds a trailing flush so a final update is not dependent on another engine callback. It also reattaches the GUI to a retained controller. These are useful repairs and should not be filed again as wholly absent functionality.

Their source presence does not establish frame-rate, battery, or thermal results. Qualify ordinary play, MultiPV analysis, a forced mate followed by engine silence, rapid navigation, orientation/recreation, and background/foreground transitions. Measure input latency and long frames on a lower-powered phone. Include memory and thermal behavior for each bundled engine and large hash/thread settings.

Engine output, clocks, opening requests, and animation should have separate update lifecycles. An engine finishing its search must deliver the final score and PV even if the UI throttles intermediate output. Cancel obsolete callbacks on new game and teardown without dropping a current final result.

Evidence: [board animation](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/view/ChessBoard.java), [current controller flush](studies/2026-12-05/closing-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/gamelogic/DroidChessController.java), [open FPS issue](https://github.com/vidar808/Droidfish_fork/issues/1), [package manifest](studies/2026-12-05/baseline-source/engines/lc0-maia/engine.json).

## Opening study, books, and learning value

### What is already useful

The enhanced corpus passed its existing validator: **4,107 legal, nonduplicate lines**, including 943 White-gambit, 203 Black-gambit, seven mutual-gambit, and 2,954 normal entries. The validator reports representation of all 500 ECO codes. Those facts establish taxonomy and data integrity, not comprehensive practical preparation or correct chess-quality judgments for every annotation.

The internal book carries compact move metadata, while the local-book selection checks candidate legality before playing. Explorer requests are ordinarily asynchronous for display, with caching, a request interval, and backoff. These are sound foundations.

Opening study could become more useful through explanations attached to an actual position: the side making the sacrifice, typical compensation, a critical defensive response, and a short continuation. Keep book frequency, game-result statistics, theoretical annotation, and engine evaluation visibly distinct. A high win rate in a selected game pool does not prove a move is best.

### O01 — Player Explorer does not match the current API contract

**Priority P1 for the Player feature; source/API contract finding.**

The Player URL omits the required `color` parameter. Its HTTP reader concatenates every response line and passes the result to a single-object parser, while the official endpoint specifies an NDJSON stream that may update during indexing. The cache key contains database and position but omits player identity, so changing player can reuse another player's cached result for the same position.

The configured base host is `explorer.lichess.ovh`; the current official contract names `explorer.lichess.org`. Compatibility of the old host was not tested with credentials, so this host difference is a migration check rather than a claimed observed outage. [Official Player endpoint](https://raw.githubusercontent.com/lichess-org/api/master/doc/specs/tags/openingexplorer/player.yaml), [official Masters endpoint](https://raw.githubusercontent.com/lichess-org/api/master/doc/specs/tags/openingexplorer/masters.yaml).

Implement database-specific request/response contracts. Include player, color, filters, and position in the cache identity; consume nonempty NDJSON records progressively; bind responses to the request generation; and expose loading, indexing, empty result, authentication failure, rate limit, and offline states distinctly. Test all of these with fixtures before a small authenticated live check.

Evidence: [request construction, 383–405](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/LichessExplorerBook.java), [response read, 358–369](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/LichessExplorerBook.java), [cache key, 478–480](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/LichessExplorerBook.java).

### O02 — Online book lookup can consume the player's clock budget

**Closing status: partly addressed; timing qualification pending.** Closing getBookMove() is cache-only and network fetching has moved to a background path. The original direct blocking call is gone; verify the total request/move deadline and clock accounting. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P2; source-level timing risk.**

Actual book move selection calls `getBookEntriesBlocking(..., 5000)`. That path may wait for rate limiting and then incur separate connect/read waits. Its argument is not a single end-to-end deadline. A display-oriented online service can therefore delay the move-production path, especially on a cache miss during a short game.

Prefetch where appropriate, apply one deadline derived from the move's remaining budget, and use an immediate local fallback when the network cannot meet it. Keep the reason visible in diagnostics. Verify with an intentionally slow local HTTP fixture and a one-minute game; measure clock accounting rather than just request completion.

Evidence: [DroidBook.getBookMove()](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/DroidBook.java), [blocking lookup](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/LichessExplorerBook.java), [request timing](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/LichessExplorerBook.java).

### O03 — Track book-builder inputs and validate the shipped reader

**Priority P2; confirmed build declaration gap.**

`buildBook` declares its generated output but not the PGN source as a task input. Incremental builds cannot reliably invalidate that task when the source changes. The separate corpus validator does not test Gradle's dependency declarations or the actual Android binary reader.

Declare source/configuration inputs and build outputs properly. Check clean versus incremental builds after a PGN edit. Add small round-trip cases for v1/v2, promotion, transposition, gambit-side metadata, conflicting annotations, truncated records, and missing assets. Use line provenance and explicit licensing for imported opening material; broad labels such as “Free/Open” are not a complete asset inventory.

Evidence: [buildBook task](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/build.gradle), [InternalBook reader](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/book/InternalBook.java), [local source catalog](studies/2026-12-05/closing-source/book-library/sources.md), [executed validator log](studies/2026-12-05/opening-validation.log).

## Remote play, security, and server reliability

Remote UCI is a distinctive capability of this fork. Direct connection, discovery, QR pairing, multiplexing, and relay fallback reduce setup effort. Existing auth, TLS, relay, and throttling tests are worth preserving. The following findings concern the actual transport and process boundaries, not the mere presence of configuration switches.

### N01 — Relay fallback bypasses direct TLS

**Closing status: source repair present; Android relay acceptance pending.** Closing client/server add TLS_READY negotiation and an end-to-end TLS upgrade through the relay. Source presence and server unit checks do not establish actual Android relay acceptance. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; confirmed source behavior.**

Direct endpoints use a TLS wrapper when `useTLS` is enabled. `connectViaRelay()` creates and returns a plain socket, and `relay_listener()` connects without TLS. The relay forwards the subsequent UCI/auth bytes. Thus a connection configured for direct TLS can fall back to a route where the relay and network can observe authentication and game traffic.

Preserve end-to-end authenticated encryption across every eligible route, or refuse an incompatible fallback and explain it. “PSK” in this protocol is a shared string sent in a `PSK_AUTH` line, not TLS-PSK cryptography. It does not protect a plaintext relay channel.

Acceptance: configure TLS with a known certificate, force direct connectivity to fail, and verify that relay use either retains server identity/encryption or is refused before credentials are sent.

Evidence: [direct strategy](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [plain relay client](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [server relay listener](studies/2026-12-05/baseline-source/chess-uci-server/chess.py).

### N02 — Requested TLS silently falls back to plaintext on certificate failure

**Closing status: partly addressed; fail-open policy remains.** Closing code improves effective TLS advertising/error messages but create_ssl_context() still returns None after certificate failure. Fail-closed startup remains proposed work. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced.**

`create_ssl_context()` returns `None` after a certificate/key load failure, and listeners accept that as no SSL context. The startup security summary uses the requested configuration flag rather than the successfully established transport state. The study reproduced the `None` result with nonexistent certificate paths.

Fail startup when TLS was requested but could not be initialized. Report effective security state from the listener/context, not configuration intent. Add a startup test proving no plaintext listener opens after a TLS initialization failure.

Evidence: [SSL context creation](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [security summary](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [probe results](studies/2026-12-05/source-probes.json).

### N03 — Authentication logs disclose credential text

**Closing status: partly addressed; relay-secret logging remains.** Closing auth logging redacts token/PSK contents and uses constant-time comparison. The client strategy log still includes the full relay session ID. The primary auth-token leak is repaired in source; complete secret redaction remains open. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced using a synthetic credential.**

`authenticate_client_multi()` logs the first 30 characters of the complete credential command at INFO level. For `AUTH ` this includes up to 25 token characters; the mismatch log also includes a credential prefix. A successful synthetic authentication reproduced the disclosure. Network strategy logs also contain the relay session identifier, which participates in access to the relay route.

Log the method, outcome, connection identifier, and safe diagnostics; redact secrets and bearer-like session values before any sink. Verify both success and failure logs using synthetic tokens. Handle existing deployed logs through the project's normal credential-management process; this study did not inspect private runtime credentials or logs.

Evidence: [auth logging](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [network strategy log](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [probe results](studies/2026-12-05/source-probes.json).

### N04 — Certificate pinning exists, but empty-pin TLS trusts any certificate

**Priority P1 for unpinned remote use; confirmed source policy.**

The client does check a configured SHA-256 fingerprint. Older documents saying pinning is wholly absent are incorrect. However, its custom trust manager accepts the server without verification when the expected fingerprint is blank; the reviewed path also lacks normal hostname-verification setup. The connection-test flow accepts a presented certificate and displays its fingerprint, which requires an explicit trust decision to be secure.

Use system trust plus hostname validation, or an explicit fingerprint/TOFU workflow with a visible first-trust decision and a hard failure on subsequent identity changes. Do not silently treat encryption as verified server identity. Test an unknown certificate, a changed pin, hostname mismatch, and cancellation during first trust.

Evidence: [trust manager](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [connection-test certificate collection](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/activities/NetworkEngineConfig.java).

### N05 — `max_connections` is not a shared connection limit

**Closing status: source repair present; integration qualification pending.** Closing handler uses a shared active_engine_clients counter across listeners. Bound pending authentication separately and qualify limits with real sockets/processes. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced with mocked processes.**

Each invocation of `client_handler()` creates its own semaphore. Different clients therefore acquire different semaphores. With `MAX_CONNECTIONS=1`, two concurrent handlers created two mocked engine processes and both remained active.

Move admission control to shared server/engine ownership. Define whether the limit covers sockets, authenticated clients, live processes, or active searches, and bound pending handshakes as well. Add a concurrency test that holds the first client while a second is refused or queued without spawning another engine.

Evidence: [per-handler semaphore](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [executed probe](studies/2026-12-05/source-probes.json).

### N06 — Warm sessions do not establish exclusive ownership

**Closing status: source repair present; integration qualification pending.** Closing SessionManager creates under the lock, records attached state, uses private overflow processes, and checks process identity at release. Preserve and exercise the new ownership regressions. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced with mocked processes.**

The session dictionary is keyed by engine name, without an active-client lease. A second acquisition can reattach to a process that has not been released. Two clients can therefore share one engine's input/output without a multiplexing policy. Creation also occurs outside the lock: two concurrent acquisitions of a missing engine created two processes but retained only one registry entry in the probe.

Use atomic reservation/creation, an explicit owner/lease, and identity-checked release. Keep search cancellation and client handoff separate from keeping hash tables warm. A client must not terminate or consume another client's session. Preserve independent engines for independent games unless a deliberate shared-analysis protocol is implemented.

Evidence: [SessionManager, 1101–1188](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [two session probes](studies/2026-12-05/source-probes.json).

### N07 — Client EOF need not finish the server handler

**Closing status: source repair present; integration qualification pending.** Closing handler uses FIRST_COMPLETED, cancels/joins paired tasks and adds bounded engine cleanup/tracking. Do not carry the original warm-reconnect xfail outcome over as a verdict on this changed source. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; reproduced.**

The server awaits `gather(process_client_commands(), process_engine_responses())`. Client EOF ends the command coroutine, but `gather` waits for the engine-response coroutine. A quiet, still-running engine can keep the handler alive instead of reaching cleanup/release. The focused probe showed the handler pending and no writer-close call after EOF; both selected warm-session tests remain expected failures in the existing integration suite.

Use first-completion ownership: close/cancel the paired direction, await task settlement, then stop/release the engine according to its lease policy. Bound terminate/wait and escalate to kill if needed. Test EOF while idle, during search, after bestmove, and during handoff; verify actual process reaping and no leftover reader task.

Evidence: [handler gather and cleanup](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [expected-failure tests](studies/2026-12-05/baseline-source/qa/integration/test_session_mgmt.py), [probe](studies/2026-12-05/source-probes.json).

### N08 — Connection setup has incomplete read/handshake deadlines

**Closing status: source repair present; Android acceptance pending.** Closing NetworkEngine adds socket stage deadlines and improved startup/cancellation handling. Silent/partial peer and blocked-handshake behavior still need actual Android receiving. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P2; confirmed source gap.**

Connect timeouts are supplied, but the reviewed client socket paths do not set read deadlines around TLS/auth/relay greeting/engine negotiation. The startup watchdog tests `startedOk && isRunning && !isUCI`; a peer that accepts TCP and sends nothing leaves those initial flags false. Blocking reads can outlive the advertised startup timeout.

Apply explicit stage deadlines, bound line lengths, close the socket to cancel blocked reads, and report the stage that failed. Keep long-running analysis reads distinct from bounded startup negotiation. Add local fixtures for a silent TCP peer, partial greeting, stalled TLS handshake, and close during negotiation.

Evidence: [socket creation](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [authentication](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [startup watchdog](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java).

### N09 — Initial retries do not establish in-game recovery

**Closing status: feature gap remains; wording improved.** Closing source and README explicitly distinguish initial retries from mid-session reconnect. Full position/options/search/clock recovery remains unimplemented. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P2; confirmed implementation/documentation gap.**

The exponential-backoff loop is used while establishing the socket. The active read loop does not re-enter it after a later disconnect. `lastPosition` and `lastGo` are recorded but not replayed. The README's reconnection wording should therefore distinguish initial connection retries from restoration of a running game/search.

Design recovery around a fresh UCI handshake, selected engine, options, full position history, search identity, and remaining clock budget. Do not blindly replay an old `go wtime/btime` command after a long outage. Provide a visible disconnected/recovering/failed state and a way to keep or export the local game.

Evidence: [initial retry](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [active read loop](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java), [recorded commands](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkEngine.java).

### N10 — Server overrides do not parse multiword UCI option names

**Priority P2; reproduced.**

The override parser assumes the option name occupies one space-delimited token. With a configured `Skill Level=20`, the study sent `setoption name Skill Level value 1`; the server forwarded value 1 without applying the override. This can undermine configured difficulty or resource-policy expectations.

Parse the complete name between `name` and `value`, including button options and names/values with spaces. Define global versus per-engine precedence and the `override` sentinel once, then test it consistently.

Evidence: [option parser](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [probe](studies/2026-12-05/source-probes.json).

### N11 — The quick-deploy example is openly exposed if followed literally

**Priority P1 for remote deployment; confirmed sample configuration.**

The shipped example binds all interfaces, disables trusted-source checks and authentication/TLS, and enables UPnP. Reachability still depends on the host/router, but the intended easy-start configuration can expose unauthenticated engine compute when reachable. This is different from the more restrictive optional defaults in code or the README's illustrative configuration.

Ship an explicit local-only profile and a separately configured authenticated remote profile. Make public exposure an informed setup choice, show effective transport/auth state, and avoid creating a port mapping for a service that has no access control. Test the actual installer/example path rather than only a minimal test config.

Evidence: [Linux example config](studies/2026-12-05/baseline-source/chess-uci-server/deploy/linux/example_config.json), [root example config](../chess-uci-server/example_config.json), [UPnP defaults](studies/2026-12-05/baseline-source/chess-uci-server/chess.py).

### Additional server and relay improvements

The baseline relay client handler slept indefinitely after pairing. Closing source adds session-bound waiter cleanup and replacement handling; qualify these changed paths rather than treating the old implementation as current. Retain tests for duplicate clients, replacement while piping, and disconnected waiters. Public relay admission also needs its own bounded pending registrations and abuse limits.

Replace wall time with monotonic time for inactivity/expiry. Drain engine stderr separately from UCI stdout where practical, so diagnostics cannot masquerade as protocol messages. Closing source also introduces heartbeat-response filtering; qualify its separation from a client's own readiness transaction. Validate optional configuration types/ranges comprehensively, and use bounded subprocess shutdown everywhere.

These are source-supported follow-ups, not additional executed failures. The server and relay copies matched at the initial comparison. Concurrent edits made that a dated observation; verify parity at release rather than treating it as a continuing guarantee.

## Files, persistence, permissions, and privacy

PGN/FEN import/export, annotations, variations, autosave, and saved application state are central product capabilities. FileProvider sharing is scoped to a `shared/` directory, which is preferable to exposing arbitrary paths. SAF-aware PGN support already exists and should be extended instead of discarded.

### D01 — PGN URI append rewrites the whole file and can report false success

**Priority P1 for data integrity; confirmed source behavior with untested failure paths.**

`appendPGNToUri()` loads the entire existing document into memory, opens the destination with `wt`, and writes the old content plus the new game. A failed write after truncation risks the original file. A null output stream still reaches the “game saved” toast; a null input stream is treated as empty content. Large archives also require full-file memory and copying.

Use an explicit result type and show success only after a completed write/close. Preserve the original through a temporary-document or provider-appropriate transactional strategy, and stream content where possible. Support cancellation and a recovery/export route when the provider cannot provide atomic replacement. Test null streams, read/write/close failures, large files, non-ASCII PGN, and revoked access.

Evidence: [URI append implementation](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/activities/util/PGNFile.java).

### D02 — Broad storage access is still part of startup

**Priority P2; confirmed source policy and UX burden.**

The manifest requests `MANAGE_EXTERNAL_STORAGE`, and startup directory creation can launch the all-files-access settings screen on Android 11+. This is not a completed migration to document-based access. Network configuration files write tokens, PSKs, and relay information as text; network logs live in shared external storage.

Keep secrets and internal working state in app-private storage, with appropriate key-backed protection where useful. Use SAF grants for user-selected PGN, books, and tablebases. Make broad access an explicitly justified advanced capability if it remains necessary for a supported workflow. Keep credentials out of normal game exports, logs, and default backup scope.

Evidence: [manifest permissions](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/AndroidManifest.xml), [startup permission route](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [NETE serialization](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/activities/NetworkEngineConfig.java), [network log location](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/engine/NetworkFileLogger.java).

### D03 — Qualify lifecycle recovery as a whole workflow

**Priority P2; integration risk, with an existing local repair acknowledged.**

The ViewModel holds a controller and byte snapshots, but is not itself process-death storage. Existing Bundle/ObjectCache and preferences serialization provide separate recovery mechanisms. The current overlay adds `attachGui()`, repairing the retained-controller reference to an old GUI. Nevertheless, `onCreate()` reuses a controller and then calls `newGame()`, while `onDestroy()` shuts down its engine. These interactions deserve explicit recreation and process-death tests rather than a blanket “ViewModel persistence complete” label.

Test short and large game trees, variations, custom FEN, promotion pending, engine thinking, orientation, activity recreation, true process death, and missing cache data. Require the same position, selected engine/strength/mode, annotations, and lawful clock state. Preserve damaged state for recovery instead of silently replacing it with a new game.

Evidence: [activity setup](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [save/pause/destroy](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/DroidFish.java), [ViewModel](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/GameViewModel.java), [ObjectCache](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/java/org/petero/droidfish/ObjectCache.java).

## Build, packaging, distribution, and operations

### B01 — The documented Docker context lacks a required build input

**Priority P1 for Docker delivery; confirmed filesystem/source finding.**

Compose uses `deploy/linux` as its build context. The Dockerfile copies `requirements.txt`, but that file exists at the server root, outside the selected context. The documented build cannot satisfy that COPY as checked out. The example also discovers engines in `engines/`, while the image installs Stockfish through apt without configuring the registry to its installed path.

Choose one canonical context/package, include dependencies deliberately, and configure the installed engine explicitly. Then verify a clean image build and one real handshake/search. Check writable secrets/PID/log paths: the Compose configuration mount is read-only, while server-secret initialization may need to persist configuration. Use a non-root runtime user and a bounded health check as part of delivery.

Evidence: [Compose context and mount](studies/2026-12-05/baseline-source/chess-uci-server/deploy/linux/docker-compose.yml), [Dockerfile COPY/install](studies/2026-12-05/baseline-source/chess-uci-server/deploy/linux/Dockerfile), [root requirements](studies/2026-12-05/baseline-source/chess-uci-server/requirements.txt), [engine registry](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [secret persistence](studies/2026-12-05/baseline-source/chess-uci-server/chess.py).

### B02 — Native packaging depends on a release task and mutable source outputs

**Priority P2; confirmed build-design risk.**

Java compilation and JNI merging depend on `copyToJniLibs`, which always depends on `externalNativeBuildRelease`, even for a debug workflow. It writes executables into `src/main/jniLibs` and silently skips a missing source binary. Existing files can therefore obscure an incomplete build, and the source tree acts as a mutable staging area.

Use variant-aware generated output directories with declared inputs/outputs and fail when a required engine is missing. Qualify a build starting with no ignored engine outputs or stale assets. The wrapper should also pin distribution checksums, and dependency versions should be recorded with a reproducible release manifest. The build script requires Java 17+, while the README's JDK 8+ prerequisite is misleading for this toolchain.

Evidence: [copy/native task wiring](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/build.gradle), [Gradle wrapper](studies/2026-12-05/baseline-source/droidfish/gradle/wrapper/gradle-wrapper.properties), [build script](studies/2026-12-05/baseline-source/build-apk.sh).

### B03 — Current distribution needs SDK and native-page qualification

**Priority P1 if Google Play delivery is intended; artifact finding plus current platform requirement.**

The app targets SDK 34. Google's current published requirement for ordinary new apps and updates is API 36; sideloading is a separate distribution route. A Play release therefore requires a toolchain/target migration and the corresponding behavior tests. [Official target-SDK requirements](https://developer.android.com/google/play/requirements/target-sdk).

The existing debug APK's inspected native load segments use **4,096-byte alignment**, including the 64-bit libraries. That is a concrete property of this artifact, not a fresh-build result. Android's guidance requires native compatibility with 16 KB devices and currently identifies **1 February 2027** as the Play update enforcement date. Rebuild and check both ELF and ZIP packaging alignment, then execute on a 16 KB environment. [Official page-size guidance](https://developer.android.com/guide/practices/page-sizes).

Evidence: [SDK configuration](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/build.gradle), [NDK/ABI configuration](studies/2026-12-05/baseline-source/droidfish/DroidFishApp/src/main/cpp/Application.mk), [existing APK inventory](studies/2026-12-05/existing-apk-inventory.json).

### B04 — Reduce package duplication before sacrificing offline functionality

**Priority P2; artifact observation and optimization proposal.**

The local debug APK is **209,033,458 bytes**, about 199.4 MiB. Its current NNUE asset is 98,511,183 uncompressed bytes. The package contains engine binaries in both `assets/<abi>/...` and `lib/<abi>/...`, and includes x86 variants even though the inspected `Application.mk` currently lists ARM ABIs. This discrepancy requires a clean package inventory; it does not prove every duplicated file can be deleted safely.

Remove demonstrably unused duplicate packaging, produce ABI-specific deliveries where appropriate, and record the supported engine/model set. Preserve a usable offline path. Consider optional verified model packs only after the simpler packaging fixes, with clear download size and offline-availability states.

No whole-APK hash or source-to-binary acceptance was performed. The inventory records path, size, entry sizes, and sampled ELF program-header alignment; it must not be used as proof that this APK represents a particular source commit.

### Operational improvements

A systemd service already exists, so “add systemd support” should not remain a wholly new roadmap item. Qualify its user, working directory, engine paths, secret/log directories, shutdown timeout, and restart behavior. Docker and standalone scripts should consume one server package; the currently identical platform copies should be generated or replaced by a canonical implementation with parity checks.

Add useful low-cost observability before a web admin interface: effective TLS/auth state, admitted clients, active engine owners, engine version, startup failure, search cancellation, and cleanup success. The current watchdog logs that its timer ran; it is not a comprehensive engine health check. Keep logs bounded and redacted.

## Testing, documentation, and maintainability

### T01 — Test the user contracts missing from the green suite

**Closing status: partly addressed; broader workflow coverage pending.** The frozen closing server suite expands to 272 passing tests, with 19 warnings. New regression coverage exists; Android UI, fresh integration on this snapshot, and CI remain separate work. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P1; demonstrated coverage gap.**

All 231 unit tests passed while the focused probes reproduced connection-limit, session-creation, active-session, EOF-cleanup, credential-logging, TLS-fallback, and multiword-option problems. Green unit tests therefore cannot stand in for the corresponding end-to-end contracts.

The repository has four inspected JVM unit-test classes and a broader inherited Android instrumentation suite. This study did not run Gradle or those device tests. QA's engine tests push binaries and exercise UCI; they do not by themselves qualify the actual Quick Play dialog, lifecycle, file providers, or accessible board. Warm reconnect tests are non-strict expected failures and remain visible technical debt.

Introduce a small release gate centered on user workflows. Separate fast pure rules/protocol tests, real socket/process tests, Android UI/lifecycle tests, and actual-engine tests. Use bounded waits and assert absence of owned subprocesses and tasks after failure. Fix inappropriate `AsyncMock` use and teardown warnings so a clean run is a meaningful signal.

There is no `.github/workflows` directory in the inspected project snapshot. Add CI for the fast checks first, followed by an explicit Android build/emulator job with source, model, ABI, and artifact identity. Do not equate a raw test count with coverage.

### M01 — Replace conflicting completion labels with verified contracts

**Closing status: partly addressed; remaining drift present.** Concurrent docs update several version/retry/security descriptions. README example keys and the TOFU roadmap item still need reconciliation; no blanket documentation-current claim follows. See the [closing review](studies/2026-12-05/closing-review.md).

**Priority P2; confirmed documentation drift.**

Examples include:

- README uses `session_keepalive_seconds` and `output_throttle_ms`; the implementation consumes `session_keepalive_timeout` and `info_throttle_ms`.
- Pinning is implemented conditionally, although older plans call it absent.
- A systemd file and mock-engine QA exist, although parts of the plan still propose adding them.
- Test-count claims lag the current 231-test result.
- The Stockfish 18 release description and local Stockfish 19 work need separate status.
- Optional platform firewall abstraction does not mean an enforcing Linux firewall backend exists.
- “Reconnection” needs to distinguish initial retry, warm process reuse, and actual in-game restoration.

Keep a concise feature matrix with implemented behavior, user entry point, verification, platform scope, and remaining limitation. Retain historical investigations with a dated status rather than making each document an independent current roadmap. Define a version/tag and changelog for releases, with artifact checksums and a minimal reproducible setup.

Evidence: [README](studies/2026-12-05/baseline-source/README.md), [current server keys](studies/2026-12-05/baseline-source/chess-uci-server/chess.py), [improvement plan](improvement-plan.md), [strengths/weaknesses](strengths-weaknesses.md), [service file](studies/2026-12-05/baseline-source/chess-uci-server/deploy/linux/chess-uci-server.service).

### Licensing and dependency maintenance

Preserve upstream attribution and license files for the application, each engine, native dependency, NNUE network, opening dataset, piece set, and optional engine/model package. The repository's overall GPL description is not a substitute for an asset-by-asset provenance record. The opening source catalog already provides a starting point, but several “Free” descriptions need exact terms and source revisions.

No current CVE audit, legal opinion, or compatibility certification was performed. Establish a repeatable dependency/asset inventory and check it when preparing a release. Avoid upgrading all libraries or native engines simultaneously with unrelated gameplay fixes; source and model changes should have distinct regression evidence.

## Priority register

Priority reflects baseline user impact. Read it together with the closing disposition: for a source-addressed item, the immediate work is affected acceptance rather than implementing the old repair again. **P1** means repair or qualify before relying on the affected play, remote, data, or release workflow; **P2** means the next reliability/usability increment. Conditional release priorities do not imply that an unobserved public deployment exists. Owner labels below are proposed responsibilities, not claims about an assigned team.

| Priority | IDs | Consumer and proposed responsibility | Smallest useful acceptance |
|---|---|---|---|
| P1 | G01, G02, G04 | Android gameplay owner: Quick Play and strength | White/Black/unlimited start matrix, move-60 boundary, engine capability cases |
| P1 | N01–N04, N11 | Network/security owner: protected remote use | Route-preserving security, bad-cert startup refusal, secret-free logs, verified identity, safe example |
| P1 | N05–N07 | Server owner: client/process isolation | Two-client admission, atomic session ownership, EOF and forced-failure cleanup |
| P1 | D01 | Persistence owner: PGN saving | Provider failure preserves original and never reports false success |
| P1 | O01 | Opening-study owner: Player Explorer | Required color, NDJSON updates, player-specific caching, explicit error states |
| P1 | B01 | Deployment owner: Docker | Clean build from documented command and configured engine handshake |
| P1 conditional | B03 | Release owner: Play/native compatibility | Target migration plus actual 16 KB and packaging checks |
| P1 | T01 | Test owner working with each repair | Regressions for the reproduced contracts and a minimal CI gate |
| P2 | G03, G05, G06 | Gameplay/engine owners | Monotonic clocks, independent UCI options, declared rules/variant behavior |
| P2 | U01, U02, D03 | Android UX/lifecycle owner | Accessible first game and lossless recreation/process recovery |
| P2 | N08–N10, O02, O03 | Runtime/book owners | Bounded setup, honest recovery, correct overrides, deadline-aware lookup, incremental book rebuild |
| P2 | A01, B02, B04, D02, M01 | Maintenance/release owners | Measured UI behavior, clean native outputs, smaller verified package, private storage, current docs |

The [CSV](studies/2026-12-05/findings.csv) contains one row per named finding, including its evidence classification and acceptance target. No implementation ownership or issue closure is implied by this study.

## Recommended delivery sequence

1. **Qualify the changed game transaction and finish engine-aware difficulty.** Closing source repairs Quick Play startup and sudden-death periods and honestly renames the settings-clock option. Exercise those changes on Android; finish negotiated difficulty and any separately intended unlimited mode.
2. **Qualify remote repairs and finish trust policy.** Exercise the closing TLS relay, shared-limit, session and cleanup changes. Complete relay-secret redaction, fail-closed TLS startup and verified server identity. Keep each original failure and its changed-source regression separate.
3. **Protect user work.** Return trustworthy PGN-save results, preserve originals on provider failure, and qualify game recovery. Keep networking failures separate from local game preservation.
4. **Restore opening-service correctness.** Implement current Player API semantics, cache identities, visible service states, and a bounded move-path lookup. Make the local book builder reproducible.
5. **Qualify one reproducible delivery.** Clean Android outputs, selected engine/model/ABI manifest, working Docker instructions, platform compatibility, artifact identity, and a concise changelog. Then broaden usability/performance testing.
6. **Improve study and casual-play UX.** Expand touch targets and board semantics, simplify task entry, add opening explanations and clearer difficulty labels, and measure whether intended users can complete the workflows.

This sequence is a dependency order, not a speculative calendar estimate. Fixes that touch disjoint paths can proceed independently. No other chess project is a prerequisite, and no new research platform is required.

## Release and follow-up acceptance matrix

| Workflow | Required scenarios | Evidence to retain |
|---|---|---|
| First game | White/Black/Random if added; each built-in engine; supported and unsupported difficulty; unlimited and timed | Actual UI assertions, selected options, first legal move, clocks/mode, prior-game handling |
| Gameplay | Castling, en passant, promotion/underpromotion, mate/stalemate, draw claims/automatic draws as supported, flag fall | Rules tests and actual UI/result/PGN checks |
| Continuation | Undo/redo, variation, custom FEN, restart, rotation/recreation, real process death, background return | Same lawful position/history/configuration and defined clock behavior |
| Analysis | MultiPV, rapid navigation, forced mate followed by silence, stop/restart, engine crash | Current final PV/score, no stale move, bounded recovery, frame/memory observations |
| Remote play | Direct TLS, relay, bad/changed pin, wrong/absent credentials, silent/partial peer, mid-search disconnect | Effective route/security identity, explicit state, remaining-time recovery, no lost local game |
| Server load/ownership | Held clients beyond limits, simultaneous same-engine requests, handoff, client EOF, hanging/crashed engine | Admitted counts, process/lease identity, bounded shutdown, no owned process/task leaks |
| Opening study | Masters/Lichess/Player, player/color changes, indexing stream, empty/401/429/offline, slow network | Contract fixtures, accurate cache/labels, local fallback, move-clock accounting |
| Data | PGN/FEN round trip, Unicode/comments/variations, large URI, revoked permission, failed/null read/write/close | Original bytes preserved, truthful result, recoverable export |
| Accessibility | TalkBack, keyboard/D-pad, promotion, flipped board, large fonts, color-independent hints | Actual rendered/device walkthrough and target/contrast checks |
| Packaging | Clean ARM and supported emulator builds, required engine files, NNUE identity, 16 KB, install/upgrade | Source/model/ABI/artifact manifest, clean build log, tested APK, upgrade result |
| Server installation | Documented standalone/Docker/systemd commands, no hidden local files, writable state paths | Fresh-environment startup/search/shutdown and effective security summary |

The acceptance matrix is proposed follow-up work. Items not executed in this study remain unverified; they are not silently counted as passes.

## Evidence and preservation

The [evidence directory](studies/2026-12-05/README.md) preserves commands, existing test results, diagnostic source/results, local source hashes, opening validation, and the existing-APK inventory. Diagnostics used synthetic credentials and mocked engine processes. The study agent changed no product source, reverted no existing work, read no private configuration, and pushed or deployed nothing. Concurrent product edits belong to their separate writer and remain distinct from this documentation delivery.

The fork has a strong chess foundation and useful feature breadth. The retained baseline diagnoses explain several concrete failures; closing source addresses seven of them and partially addresses others. The next useful work is to qualify those repairs and resolve the remaining difficulty, trust, data, opening-service, accessibility, and delivery issues. Real-device UX and a source-bound clean release remain unverified.
