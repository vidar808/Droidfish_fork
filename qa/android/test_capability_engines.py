from qa.android.capability_support import instrumentation


def test_three_bundled_engines_in_installed_apk():
    receipt = instrumentation("android-engines", ["org.petero.droidfish.LocalEngineCapabilityTest"], timeout=150)
    assert receipt["executed_tests"] == 3
