import pytest

from qa.android.capability_support import adb, instrumentation


def test_actual_talkback_touch_exploration_and_double_tap_moves():
    installed = adb("shell", "pm", "path", "com.google.android.marvin.talkback")
    if installed.returncode or "package:" not in installed.stdout:
        pytest.skip("Actual TalkBack package must be installed on the disposable emulator")
    receipt = instrumentation("android-talkback", ["org.petero.droidfish.TalkBackBoardTest"],
                              extra=("-e", "talkback", "true", "--no-hidden-api-checks"), timeout=120)
    assert {(c["classname"], c["name"]) for c in receipt["cases"]} == {
        ("org.petero.droidfish.TalkBackBoardTest", "talkBackCanPlayInBothOrientations"),
        ("org.petero.droidfish.TalkBackBoardTest", "talkBackCanChooseOpeningBook"),
    }
