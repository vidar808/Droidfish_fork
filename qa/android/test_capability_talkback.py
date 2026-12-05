import pytest

from qa.android.capability_support import adb, instrumentation


def test_actual_talkback_touch_exploration_and_double_tap_moves():
    installed = adb("shell", "pm", "path", "com.google.android.marvin.talkback")
    if installed.returncode or "package:" not in installed.stdout:
        pytest.skip("Actual TalkBack package must be installed on the disposable emulator")
    instrumentation("android-talkback", ["org.petero.droidfish.TalkBackBoardTest"],
                    extra=("-e", "talkback", "true"), timeout=120)
