"""Keep an actual remote stack alive for Android instrumentation only."""
import argparse
import asyncio
import json
from pathlib import Path

from qa.remote.stack import Stack


async def run(output):
    s = Stack(output.parent / "tls")
    try:
        await s.start()
        output.write_text(json.dumps(s.android_config()))
        # Closing stdin is the parent's explicit shutdown signal.
        await asyncio.to_thread(input)
    except EOFError:
        pass
    finally:
        await s.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--ready", type=Path, required=True)
    args = parser.parse_args()
    asyncio.run(run(args.ready))
