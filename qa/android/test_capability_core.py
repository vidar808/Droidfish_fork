from qa.android.capability_support import instrumentation


def test_inherited_android_rules_files_clocks_and_books():
    names = ["MoveTest", "PieceTest", "PositionTest", "MoveGenTest", "TextIOTest",
             "GameTest", "GameTreeTest", "TimeControlTest", "PGNFileTest", "SpeechTest"]
    classes = ["org.petero.droidfish.gamelogic." + name for name in names]
    classes += ["org.petero.droidfish.book." + name for name in
                ["BookTest", "PolyglotBookTest", "EcoTest", "LocalExplorerTest"]]
    classes += ["org.petero.droidfish.ObjectCacheTest",
                "net.margaritov.preference.colorpicker.AHSVColorTest",
                "org.petero.droidfish.tb.ProbeResultTest"]
    receipt = instrumentation("android-core", classes)
    assert receipt["executed_tests"] >= len(classes), "selected classes silently omitted"
    assert set(classes) <= {case["classname"] for case in receipt["cases"]}
