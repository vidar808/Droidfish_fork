"""Opt-in bare-UCI Rodent diagnostic. Native crashes remain actual failures."""
import argparse
import os
from pathlib import Path

from qa.android.capability_support import instrumentation


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if not args.device.startswith("emulator-"):
        parser.error("select a disposable emulator serial")
    args.output.mkdir(parents=True, exist_ok=False)
    os.environ.update(QA_ANDROID_SERIAL=args.device, QA_RESULTS=str(args.output.resolve()))
    instrumentation("rodent-first-search", ["org.petero.droidfish.LocalEngineCapabilityTest#bundledRodent"],
                    extra=["-e", "qaOmitNewGame", "true"], timeout=45)


if __name__ == "__main__":
    main()
