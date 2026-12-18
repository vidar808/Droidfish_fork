# Current status

Updated 18 December 2026 UTC. Scope: Pawncraft (this DroidFish fork), its bundled engines, the opening data, and the Python UCI server and relay.

`master` holds the server setup work (safe first-run configuration, pairing by QR code, six-digit code or file, the Windows server window), the user guide, the Android review series (issues #29 to #46: the play screen, game editing, the book chooser and PGN file safety), and since 18 December the limits on what a paired device can make an engine use, the connection check by `PING`, the evaluation bar and the win/draw/loss display. Every automated check below passes on it. What automation cannot show is listed under [Still open](#still-open).

## Checked on 18 December 2026

| Check | Result |
|---|---|
| Device tests on local emulators (`qa/android/run_instrumentation.py`) | Android 16 (API 36) and Android 11 (API 30): 241 tests, 0 failed. Android 8 (API 26) and Android 5 (API 21): 236 tests, 0 failed; the five `PgnProviderTest` cases need Android 10. |
| ARM engines under translation (`qa/android/arm_engines.py`, API 30 image) | 74 checks in two repetitions, 0 failed: handshake, a legal move, `stop`, `quit` and end of input during a search for Stockfish (no-dot-product build), Rodent IV (also its playing styles) and Patricia on arm64-v8a, and for all four builds on armeabi-v7a. The arm64 dot-product Stockfish build is skipped: the translator lacks that extension, and the app runs the no-dot-product build on such CPUs (`EngineUtil.isSimdSupported`). |
| JVM tests and lint gate (`qa/check_lint.py`) | 236 passed; 0 NewApi, MissingSuperCall, MissingPermission or WrongConstant issues |
| Debug APK (`qa/inspect_apk.py --require-16k`) | Stockfish network, opening book and 15 engine files verified; 64-bit engines are 16 KB compatible |
| Quick QA profile (`qa/run.py --profile quick --strict`) | Passed: 610 server tests (with the 26 tests of the server window), 43 runner, 11 gameplay, 2 opening-data and 13 deployment cases |
| Documentation (`qa/system/test_docs.py`) | Every link and anchor in the documentation resolves |
| GitHub CI | [Android emulator tests](https://github.com/vidar808/pawncraft/actions/workflows/android-emulator.yml) (build, JVM tests, lint gate, then Android 5, 11, 16 and the 16 KB image) and [DroidFish QA](https://github.com/vidar808/pawncraft/actions/workflows/qa.yml) run on pushes to `master`; the latest run there is the result for the current commit. |

Not part of these device runs: three TalkBack cases, which need an emulator with TalkBack (`-e talkback true`); the thermal case below Android 10; `RemoteCapabilityTest` and the tablebase `ProbeTest`, which need their fixtures and run through `qa/run.py`. The Android 14 image and the 16 KB image were not run locally this time; CI runs the 16 KB image.

## The review series on older Android

The series was tested by its authors on Android 14 and 16. On Android 5, 8 and 11 several of its device tests failed for reasons in the tests, not in the app: the on-screen keyboard opens with a dialog and covers its buttons or takes the Back key; a drawer takes the focus only when it has slid in; 200 % text is offered from Android 14 only. The tests now handle these, and each was confirmed on the affected version.

The emulators of GitHub CI are slower than local ones and showed three more of these on 18 December (a tap lost while a dialog closes, a menu row tapped before the drawer has started to slide in, a result tapped while its list opens), and a busy local machine showed a fourth (a screen reader's copy of a move that was out of date). Those tests now wait for what they tap, or read again.

One limit of the app is recorded, not fixed: labels in the Opening Explorer shrink to fit only from Android 8. On Android 5 to 7 a long label wraps at the largest text size.

Open follow-ups from the series: TalkBack and keyboard focus after rotation, in dialogs and in the menu drawer ([#37](https://github.com/vidar808/pawncraft/issues/37), [#43](https://github.com/vidar808/pawncraft/issues/43), [#44](https://github.com/vidar808/pawncraft/issues/44), [#46](https://github.com/vidar808/pawncraft/issues/46)), and the low contrast of the selected row in the book chooser.

## Earlier results, not repeated since

From the run of 5 December 2026 ([report](../archive/qa-followup-2026-12-05.md)):

- Release APKs and the Play bundle (`inspect_release.py`): per-ABI APKs carry only their ABI; the bundle has all ABIs, no all-files permission, and keeps the network uncompressed.
- Real TalkBack 14.2 on Android 14: exploring the board and playing moves by double tap, in both orientations.
- Container deployment: a fresh container and a Compose restart keep configuration and data and complete real searches.
- Visual check of system bars on Android 16 for the main screen, settings, board editor and trainer.

## Still open

[GitHub Issues](https://github.com/vidar808/pawncraft/issues) is the work queue. [Issue #3](https://github.com/vidar808/pawncraft/issues/3) lists what needs real devices or environments, which automated passes do not close: physical ARM phones, pairing over real networks, an installed systemd service, signed release upgrades and Play delivery, live accounts and real tablebases. [Issue #12](https://github.com/vidar808/pawncraft/issues/12) tracks the next closed-testing release on Google Play.

See [CONTRIBUTING.md](../../CONTRIBUTING.md) for how changes are linked to issues and reviewed, [the QA guide](../../qa/README.md) for the commands, and the [roadmap](roadmap.md) for what is planned.
