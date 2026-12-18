# DroidFish acceptance checks

This register covers capabilities that a passing automated profile does not fully qualify. Use the **local DroidFish fork**, its installed APK and its Python server. Other chess projects are outside scope. Record the source manifest, APK SHA-256, device/API/ABI, engine identity, configuration and observed result with each run. Use synthetic games, credentials and a disposable device; preserve failed attempts.

The live qualification queue is [issue #3](https://github.com/vidar808/pawncraft/issues/3); consult [current status](../docs/development/current-status.md) for executed follow-ups. The play board has focused `android-ui` and opt-in actual `android-talkback` regressions. UX-02 below still covers the wider application.

Status values: `PASS`, `FAIL`, `BLOCKED` (state the prerequisite), `NOT RUN`. A blocked or unrun check is not a pass. A release decision must identify which remaining gaps are acceptable for that release.

| ID | Area and scenario | Procedure and acceptance |
|---|---|---|
| UX-01 | First launch and navigation | Fresh install; choose a local opponent and start a game without instructions. Record taps, unclear labels and hidden long-press actions. Play, analysis and replay modes must be distinguishable. |
| UX-02 | Accessibility | Navigate launch, board, game settings, engine settings, file picker and remote setup using TalkBack and external keyboard. Verify square/piece/selection announcements, focus order, touch target sizes and announced move/error messages. |
| UX-02a | Move history | Open `1. e4 e5 (1... c6 {Caro-Kann draft} 2. Nf3) 2. Nf3 Nc6 *`. Tab into notation, browse with arrows and use Home and End on a long score. Only Enter or Space should change the position. Check both Nf3 moves. Verify Tab and Shift+Tab leave and re-enter the list, and long press still opens Edit Game. With TalkBack, explore c6 after visiting the game menu, rotate, double-tap and confirm the c6 pawn. Repeat with compact text space, the analysis panel open and comments or variations hidden. Listen for the side, number, branch and visible comments. |
| UX-02b | Game editing | Use UX-02a with e5 selected. Browse c6 and press Ctrl+E or touch and hold c6. Both the menu and comments must identify e5. Try both board menus and use TalkBack to open Edit Game. At 130% text with the keyboard open, rotate while editing, check the caret and reach Save and Cancel. Enter an invalid annotation, then $14. Verify validation keeps both comments, Cancel and Back leave the PGN intact, and Save survives export and reload. Promote and demote the c6 line from its Nf3. Cancel deletion, then delete c6 and check that e5 and its replies survive. At the start verify a distinct all-moves warning. Use a disposable game. |
| UX-02c | TalkBack menu transitions | With TalkBack on, double-tap Main menu and explore Select Opening Book. Check that the menu row is spoken, then double-tap it once. Confirm that the dialog announces the current book. Explore ECO openings and double-tap once. Verify the choice on return, reopen the dialog and use Back. Check that the board is reachable and no underlying square was played. Repeat in landscape and at 130% text. Record the spoken labels, any unexpected focus changes and the Android and TalkBack versions. |
| UX-02d | Edit Headers | Load `1. f3 e5 2. g4 (2. e4 {Alternative}) Qh4# 0-1`. At the start and on e4, open Ctrl+E → Edit Headers. Confirm TalkBack reads Black’s win and the checkmate reason together. There must be no result selector. Save a player name. Use an unfinished game to change the result, then test Cancel and Back. Verify the PGN after export and reload, including annotations. At 130% text with the keyboard open, rotate a small phone and verify the focused field and both actions remain reachable. |
| UX-03 | Display and localization | Small phone and tablet; portrait/landscape, large font, light/dark and high-contrast themes. Dialog actions and clocks remain visible; untranslated strings and clipped controls are failures. |
| GAME-01 | Colors and opponents | Start as White and Black against each bundled engine; also two-human, engine-v-engine, analysis and replay. Verify who moves first, board orientation, legal interaction and a clear current mode. Automation currently samples White/Black against a real remote engine. |
| GAME-02 | Strength and personalities | Minimum, middle and maximum settings for each engine; change engine after configuring strength. Inspect actual advertised UCI options and emitted settings. Unsupported controls must be identified. A legal move does not establish a calibrated Elo rating or personality fidelity. |
| GAME-03 | Time presets and settings | Select every Quick Play time preset, including “Time control from Settings”; use a custom staged control and increment. Compare actual initial clocks, per-move increments and period rollover with selection. Repeat with both colors. |
| GAME-04 | Clock lifecycle | Background/foreground, screen off, rotation, wall-clock adjustment and delayed engine response during a timed game. Verify elapsed thinking time, active side, flag handling and no negative or restored time. |
| GAME-05 | Rules and end states | Play castling through check refusal, pinned en passant, all four promotions, mate, stalemate, repetition and move-count draws. Verify UI result, move history and exported PGN. State explicitly which variants are supported; do not infer Chess960 support. |
| GAME-06 | Navigation and editing | Undo/redo across captures and promotion; create and switch variations, comments and NAGs; paste/edit FEN with a nonstandard start. Analysis and notation must track the selected position without losing branches. |
| ANALYSIS-01 | Engine interaction | Stop/start analysis, change MultiPV, Hash and Threads, switch engine, enable pondering, then resume play. No stale analysis or move from the previous position; options remain independent between engines. |
| DATA-01 | PGN and file providers | Import, append, replace and export multi-game PGN through local storage and a document provider. Test canceled picker, denied/revoked permission, read-only document, disk full and interrupted write. Original file survives failed replacement; error gives a useful next action. |
| DATA-02 | Recovery and upgrade | Save a branching game, background, terminate process and reopen; repeat across APK upgrade and low-storage condition. Position, annotations, clocks and engine selection restore consistently or explain the recovery limitation. |
| BOOK-01 | Books and explorer | Switch built-in, Polyglot and supported external book formats; import a local opening collection and browse it offline. Confirm correct position, moves, labels, provenance and predictable missing/corrupt-file behavior. |
| BOOK-01a | Book chooser | On a disposable game, choose a source from the main menu and check the same selection in Settings. Browse with arrows, cancel with Back and repeat with Enter. Try TalkBack, 130% text, landscape and a long name. Move a test file away with the picker open, then choose it. The warning must leave the saved row checked. If the active file disappeared, verify the warning and fallback after Cancel. Restore the file and retry. Cancel a real document pick and try an invalid replacement. Confirm the source and original bytes survive. |
| BOOK-02 | Live explorer | With a separately supplied test account/token, query allowed sources, then simulate offline, timeout, rate limit and rejected token. Distinguish no-data from network/authentication errors; show loading/cancel state. Never include the token in evidence. |
| TB-01 | Tablebases | Install a small known tablebase set, select its path and analyze reference winning/drawn positions. Verify displayed result, missing-file handling and storage permissions. |
| NET-01 | Real LAN discovery | Phone and server on a test LAN: mDNS discovery, multiple engines, selection and cancellation. Check wrong interface, missing multicast and server removal. No stale discovered entry or silent connection to the wrong endpoint. |
| NET-02 | QR and connection files | Import a generated `.chessuci` file and scan the actual QR with a camera. Verify host, ports, auth, TLS pin, relay and selected engine survive round trip. Reject malformed/oversized/incompatible payloads with a useful error. |
| NET-03 | Direct and relay on distinct hosts | Separate Android device, server and relay; test direct TCP in an intentional local-only setup, pinned TLS and relay fallback. Confirm the remote engine's identity and legal replies. Local emulator/loopback acceptance does not prove WAN routing. |
| NET-04 | Identity and credentials | Valid and invalid token/PSK; missing, changed and incorrect certificate pin; unavailable direct route and relay. Authentication or identity rejection must not lead to a weaker unconfigured transport. Check displayed failure and retry/cancel behavior. |
| NET-05 | Interrupted game | Drop Wi-Fi, stop relay/server and change network while thinking and while waiting for a human move. Preserve the local game tree and explain the interruption. If recovery is offered, verify position, clocks, options and outstanding search. Warm engine reuse alone is not automatic in-game reconnect. |
| NET-06 | Sharing and logs | Export connection configuration, inspect app/server logs and relay status using synthetic credentials. Secrets must not appear in logs or unintended UI/share destinations; shared configuration must clearly indicate its sensitivity. |
| OPS-01 | Fresh standalone install | In a disposable Linux environment create the documented account, venv, paths and config, then start/stop/restart the installed systemd service. Verify engine registration, writable output paths, least-privilege runtime and reboot behavior. Template checks alone do not qualify installation. |
| OPS-02 | Fresh container | Run `python3 qa/run.py --suite container-runtime --strict` with a working local Docker daemon. The suite includes fresh-container search and the documented Compose service with isolated resources, restart/recreation and persistent configuration/data. Verify deployment-specific engine selections, filesystem permissions and host configuration separately. |
| OPS-03 | Exposure and effective settings | Use only a controlled test network. Follow the sample installation path and inspect actual listening addresses, auth/TLS state, firewall and UPnP behavior. Document any public route before enabling it. Never infer safe deployment from a loopback fixture. |
| RELEASE-01 | Packaging matrix | Clean builds for advertised ABIs, minimum supported API, current API and a 16 KB page-size environment; verify all bundled engines and NNUE assets at runtime. Validate signed release, upgrade and licensing notices separately from debug acceptance. |
| PERF-01 | Resource and endurance | Record cold launch time, board responsiveness, frames, memory, engine CPU/threads, battery/thermal behavior and retained processes over a timed session with analysis and network loss. Set a baseline before choosing numerical release budgets. |

## Result template

```text
Check ID:
Status:
Date/operator:
Source manifest / APK SHA-256:
Device/API/ABI / engine identity:
Synthetic configuration and prerequisites:
Steps actually performed:
Expected / observed:
Evidence paths (redacted):
Issue / impact / next action:
```

Recommended next automation: all time-control selections and engine-specific settings; lifecycle and clock recovery; document-provider failure fixtures; real-device discovery/QR import; accessibility checks. Keep perceptual usability review, rating validation and thermal measurements as separately evidenced work.


### DATA-01 walkthrough

Use a disposable collection with two named games, a variation, and a comment. Keep a copy and record its SHA-256. Run `PgnProviderTest` on API 29 or later for controlled provider faults, and `PgnRecoveryTest` for activity results. Test the real system picker separately.

1. Cancel Import files and Export game. Confirm the position, annotations, and last successful file remain intact.
2. Import the collection twice. Check that the second copy has a different name. On a local copy, insert after the last game and replace the first game. Check the middle game byte for byte.
3. Change the local file while the save list is open. Try to replace a game. Verify the changed file survives and Save a copy opens the name field. Cancel and repeat with a new name. Check the game, variation, comment and last file after a background process restart.
4. Choose Export PGN file and select the original nonempty document in the system picker. Check that its bytes survive. Use Choose another file and verify that the new document matches the edited collection. Export game should contain only the current game.
5. Repeat with a read-only location, a withdrawn grant, an interrupted write, and a full disposable volume when available. Record which faults were simulated. Verify existing bytes and check for useful recovery actions. A provider may leave a new partial document after an interruption.
