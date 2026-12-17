"""Runs the relay server in ..\\..\\relay_server.py from this directory.

A real file, not a symlink: Git for Windows and ZIP downloads turn symlinks
into text files that Python cannot run. Config, logs and the PID file stay in
this directory.
"""

import os
import runpy
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))

if __name__ == "__main__":
    target = os.path.join(ROOT, "relay_server.py")
    if not os.path.isfile(target):
        sys.exit(f"ERROR: {target} is missing. Keep the whole chess-uci-server "
                 "folder together; deploy\\windows does not work on its own.")
    os.environ.setdefault("CHESS_UCI_HOME", HERE)
    sys.path.insert(0, ROOT)
    runpy.run_path(target, run_name="__main__")
