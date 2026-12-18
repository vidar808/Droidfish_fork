# Pawncraft: the Android app

This folder holds the source of the Pawncraft app and its three bundled engines. Pawncraft is a fork of [DroidFish](https://github.com/peterosterlund2/droidfish) by Peter Österlund; the folder and the Java packages keep the DroidFish name.

| You are looking for | Go to |
|---|---|
| How to use the app | [User guide](../docs/README.md) and [user manual](../docs/reference/manual.md) |
| What this fork changes in DroidFish | [FORK_CHANGES.md](FORK_CHANGES.md) |
| The engine server for a computer | [`chess-uci-server/`](../chess-uci-server/README.md) |
| How the app is built inside | [Architecture](../docs/development/architecture.md), [game logic](../docs/development/game-logic.md), [network engines](../docs/development/network-engines.md) |
| What is tested, and what is not yet | [Current status](../docs/development/current-status.md) |

## Build

You need Git LFS, JDK 17 or newer, Android SDK 36 and NDK 28.2.13676358.

```bash
git lfs pull                               # fetches the Stockfish network (about 100 MB)
cd droidfish
./gradlew :DroidFishApp:assembleDebug      # APK in DroidFishApp/build/outputs/apk/debug/
```

The first build also compiles the engines for four processor types and takes a while.

| Task | What it does |
|---|---|
| `:DroidFishApp:assembleDebug` | Debug APK |
| `:DroidFishApp:testDebugUnitTest` | Unit tests on the computer |
| `:DroidFishApp:assembleDebugAndroidTest` | Test APK for a device or emulator |
| `:DroidFishApp:lintDebug` | Lint. `python3 qa/check_lint.py` (from the repository root) fails on the kinds of issue that are not allowed |
| `:DroidFishApp:assembleRelease -PabiSplits` | Signed release: one APK per processor type and a universal one. Needs the release key; see the [main README](../README.md#build-from-source) |

The `play` build type is the Google Play variant. It does not ask for access to all files.

## Test

The [QA guide](../qa/README.md) describes all test profiles. From the repository root:

```bash
python3 qa/run.py --profile quick --strict                       # no device needed
python3 qa/android/run_instrumentation.py --serial emulator-5554 \
    --apk droidfish/DroidFishApp/build/outputs/apk/debug/DroidFishApp-debug.apk \
    --test-apk droidfish/DroidFishApp/build/outputs/apk/androidTest/debug/DroidFishApp-debug-androidTest.apk \
    --output /tmp/device-results
```

## Layout

| Path | Contents |
|---|---|
| `DroidFishApp/src/main/java/org/petero/droidfish/` | The app. `DroidFish.java` is the main screen. |
| `…/activities/` | The other screens: board editor, opening explorer, settings, engine options, network server, connection test |
| `…/gamelogic/` | Rules, move generation, the game tree, PGN, clocks |
| `…/engine/` | Starting and talking to engines: built-in, engine apps, network |
| `…/book/` | Opening books, the explorer databases, repertoire training |
| `…/tb/`, `…/view/` | Endgame tablebases; the board and the move list |
| `DroidFishApp/src/main/cpp/` | Engines and native code: `stockfish/`, `rodent/`, `patricia/`, tablebase probing (`gtb/`, `rtb/`) |
| `DroidFishApp/src/main/assets/` | The Stockfish network, Rodent's styles and books, the bundled opening book |
| `DroidFishApp/src/test/`, `src/androidTest/` | Unit tests and device tests |
| `store/` | Store listing and the website |

## Rules for changes

- The app runs on Android 5.0 (API 21) and newer. Code and device tests must not use `java.nio.file`, streams, `String.join` or `Map.computeIfAbsent`. Lint checks this.
- For files, use `FileUtil.storageRoot()`, never `Environment.getExternalStorageDirectory()`.
- Texts go in `res/values/strings.xml`. The 13 translations fall back to English for new texts.
- Read [CONTRIBUTING.md](../CONTRIBUTING.md) before sending a change.

## License

[GPL-3.0](COPYING), as DroidFish. Stockfish and Rodent IV are GPL-3.0 too; Patricia is under the [MIT License](DroidFishApp/src/main/cpp/patricia/LICENSE).
