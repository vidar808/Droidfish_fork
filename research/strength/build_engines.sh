#!/bin/sh
# Build desktop (x86_64 Linux) binaries of the three engines bundled in the app,
# from the same sources and defines as the Android build (DroidFishApp/src/main/cpp),
# for strength measurements on a PC. Output: research/strength/bin/
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
CPP="$HERE/../../droidfish/DroidFishApp/src/main/cpp"
OUT="$HERE/bin"
CXX=${CXX:-g++}
mkdir -p "$OUT"
JOBS=$(nproc 2>/dev/null || echo 4)

echo "Stockfish 19 (net loaded from the APK asset via EvalFile)"
SF="$CPP/stockfish"
SF_SRC=$(sed -n '/SF_SRC_FILES := \\/,/^$/p' "$SF/Android.mk" | tr -d '\\\t' | sed '1d' | tr '\n' ' ')
(cd "$SF" && $CXX -std=c++17 -O3 -flto=auto -DNDEBUG -DNNUE_EMBEDDING_OFF -DUSE_PTHREADS \
    -DIS_64BIT -DUSE_POPCNT -DUSE_SSE41 -msse4.1 -mpopcnt $SF_SRC -o "$OUT/stockfish" -lpthread)

echo "Rodent IV"
RD="$CPP/rodent"
RD_SRC=$(sed -n '/LOCAL_SRC_FILES := \\/,/^LOCAL_CFLAGS/p' "$RD/Android.mk" | sed '1d;$d' | tr -d '\\\t' | tr '\n' ' ')
(cd "$RD" && $CXX -std=c++14 -O3 -fno-exceptions -DNO_MM_POPCNT -DIS_64BIT $RD_SRC -o "$OUT/rodent4" -lpthread)

echo "Patricia"
# Its INCBIN network paths are relative to the app module directory.
APP="$CPP/../../.."
PT="src/main/cpp/patricia/src"
(cd "$APP" && gcc -std=c11 -O3 -c "$PT/fathom/src/tbprobe.c" -o "$OUT/tbprobe.o" && \
  $CXX -std=c++20 -O3 -DIS_64BIT -mavx2 -mbmi -I"$PT" "$PT/patricia.cpp" "$OUT/tbprobe.o" \
    -o "$OUT/patricia" -lpthread)
rm -f "$OUT/tbprobe.o"
ls -l "$OUT"
