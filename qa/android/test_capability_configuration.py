from qa.android.capability_support import instrumentation


def test_actual_gameplay_configuration_matrix():
    receipt = instrumentation("android-configuration", ["org.petero.droidfish.GameplayConfigurationTest"], timeout=240)
    assert receipt["executed_tests"] == 21, "configuration scenarios silently omitted"
