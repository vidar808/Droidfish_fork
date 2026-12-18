import pytest

from qa.android.capability_support import grouped_instrumentation


def presets(side):
    return [side + preset for preset in
            ("Bullet", "ThreeMinutes", "FiveMinutes", "TenMinutes", "Increment", "Classical")]


GROUP_TIMEOUT = 90
GROUPS = {
    "white-presets": {"GameplayConfigurationTest": presets("white")},
    "black-presets": {"GameplayConfigurationTest": presets("black")},
    "settings": {"GameplayConfigurationTest": [
        "whiteSettingsCallback", "blackSettingsCallback",
        "whiteSettingsClockAppliedByActualController", "blackSettingsClockAppliedByActualController",
        "differentEngineStrengthEndpoints", "unsupportedStrengthUsesFullStrength",
        "rememberedChoicesAndCancelDoNotApplyNewChoices", "invalidSavedPresetFallsBackToFiveMinutes",
        "monotonicGameClockAdvancesDuringSleep",
    ]},
}


@pytest.mark.timeout(len(GROUPS) * GROUP_TIMEOUT + 60)
def test_actual_gameplay_configuration_matrix():
    grouped_instrumentation("android-configuration", GROUPS, timeout=GROUP_TIMEOUT)
