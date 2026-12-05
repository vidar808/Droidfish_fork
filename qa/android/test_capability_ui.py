from qa.android.capability_support import instrumentation


def test_board_accessibility_keyboard_animation_and_final_mate_line():
    classes = ["org.petero.droidfish." + name for name in
               ("BoardAccessibilityTest", "BoardAnimationTest", "MateAnalysisDisplayTest")]
    receipt = instrumentation("android-ui", classes, timeout=180)
    assert set(classes) <= {case["classname"] for case in receipt["cases"]}
