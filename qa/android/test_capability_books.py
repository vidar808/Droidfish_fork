from qa.android.capability_support import instrumentation


def test_chooser_and_import_recovery():
    chooser = "org.petero.droidfish.BookChooserTest"
    receipt = instrumentation("android-books", [chooser])
    expected = {
        "boardCancelRechecksActiveFileAndRefreshesHint",
        "cancelFromChooserReturnsToBoardAndKeepsSelection",
        "failedReplacementKeepsWorkingBookAndReturnsToBoard",
        "invalidBinaryOffersRetryWithoutChangingSelection",
        "keyboardBrowsesWithoutSelectingAndBackReturnsToBoard",
        "legacyPathsResolveAndIncompleteCtgBooksAreUnavailable",
        "menuKeyAfterTouchMovesTheCursorIntoTheDrawer",
        "missingSelectionIsVisibleAndCanBeChangedWithoutEnablingOnlinePlay",
        "onlineChoiceNeedsBothTokenAndOptInAndNeverShowsTheToken",
        "returningFromSettingsShowsMissingFileAndChooserLink",
        "savedFileVanishingUpdatesFallbackWithoutChangingTheSelection",
        "vanishedFileRestoresRadioAndCanBeRetried",
    }
    assert {(c["classname"], c["name"]) for c in receipt["cases"]} == {(chooser, name) for name in expected}
