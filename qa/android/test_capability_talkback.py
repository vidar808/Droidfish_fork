import pytest

from qa.android.capability_support import adb, grouped_instrumentation


GROUP_TIMEOUT = 120
GROUPS = {
    "board": {"TalkBackBoardTest": ["talkBackCanPlayInBothOrientations"]},
    "headers": {"TalkBackBoardTest": ["talkBackCanExploreTheFixedHeaderResult"]},
    "chooser": {"TalkBackBoardTest": ["talkBackCanChooseOpeningBook"]},
}


@pytest.mark.timeout(len(GROUPS) * GROUP_TIMEOUT + 60)
def test_actual_talkback_touch_exploration_and_double_tap_moves():
    installed = adb("shell", "pm", "path", "com.google.android.marvin.talkback")
    if installed.returncode or "package:" not in installed.stdout:
        pytest.skip("Actual TalkBack package must be installed on the disposable emulator")
    grouped_instrumentation("android-talkback", GROUPS, timeout=GROUP_TIMEOUT,
                            extra=("-e", "talkback", "true", "--no-hidden-api-checks"))
