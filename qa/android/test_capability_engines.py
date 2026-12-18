from qa.android.capability_support import instrumentation


def test_three_bundled_engines_in_installed_apk():
    engines = "org.petero.droidfish.LocalEngineCapabilityTest"
    receipt = instrumentation("android-engines", [engines], timeout=150)
    expected = ["bundledPatricia", "bundledRodent", "bundledStockfish", "rodentOffersItsStylesAndLoadsOne"]
    assert sorted((c["classname"], c["name"]) for c in receipt["cases"]) == [(engines, name) for name in expected]
