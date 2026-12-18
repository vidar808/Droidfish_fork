import pytest

from qa.android.capability_support import grouped_instrumentation


GROUP_TIMEOUT = 120
GROUPS = {
    "board": {
        "BoardAccessibilityTest": [
            "squaresSelectionLegalMovesAndFlip", "keyboardMovesFollowBothOrientations",
            "illegalMoveIsRejectedByController", "engineTurnHasNoMoveActions",
            "oneTouchAndPromotionUseExistingMoveFlow", "firstLayoutAndResizeExposeBoundsBeforeDraw",
            "captureAndMateAreAnnounced",
        ],
        "BoardAnimationTest": ["completedMoveHasNoStaleAnimationFrame"],
    },
    "history-recovery": {
        "MoveHistoryTest": [
            "browseAndActivateRepeatedMovesInDifferentBranches", "tabReturnsAndRebuildKeepsUnplayedCursor",
            "longScoreStaysAboveAnalysisAndEmptyGameHasNoTargets", "onlyRenderedMovesAreActionableAndOldActionsExpire",
            "blackStartAndNestedRepliesHaveTheirOwnMoveNumbers", "wrappedMoveOnlyRespondsOnItsGlyphs",
        ],
        "GameContinuityTest": ["editorRecreationKeepsInvalidDraftAndTool"],
        "GameRecoveryTest": [
            "pausedRestorePreservesExactElapsedTime", "laterReplySupersedesOnlyItsOwnSnapshot",
            "missingOrTruncatedCacheFallsBackToLastGoodPause",
        ],
        "PgnRecoveryTest": [
            "canceledPickersDoNotChangeFileGameOrSaveHash", "wholeFilePickerExportsBothGamesAndKeepsDraft",
            "providerFailureOffersNewDestinationWithoutChangingGame",
            "failedLocalSaveReturnsToBoardWithCopyAction",
        ],
    },
    "editing": {"GameEditingTest": [
        "invalidAnnotationKeepsDraftAndSaveUpdatesOnlySelectedMove", "cancelBackAndChangedSelectionDiscardDraft",
        "bothBoardMenusCanReorderTheSameRepeatedMove", "deleteRequiresCurrentTargetAndPreservesOtherLines",
        "keyboardHeightChangesKeepAFieldAndBothActionsReachable",
        "startingPositionHasOneGameCommentAndNoMoveAnnotation", "accessibilityHoldOnAnotherMoveNamesBoardSelection",
        "shortcutEditsSelectionWhileKeyboardBrowsesAnotherLine", "nestedForkStillNamesTheEarlierBranch",
    ]},
    "headers": {"HeaderEditingTest": [
        "checkmateLocksOnlyTheScoreAtStartAndOnAnotherLine", "explainsWhiteMateStalemateAndInsufficientMaterial",
        "editableResultSurvivesExportAndKeepsTheSelectedVariation", "cancelBackAndChangedPositionDoNotApplyDrafts",
        "bothWinsCanBeSavedAndReopened", "labeledFieldsAndActionsFitAboveALandscapeKeyboard",
    ]},
    # This test can spend a minute waiting for engine analysis to settle.
    "mate": {"MateAnalysisDisplayTest": ["finalMateLineReachesTheScreen"]},
}


@pytest.mark.timeout(len(GROUPS) * GROUP_TIMEOUT + 60)
def test_board_accessibility_keyboard_animation_and_final_mate_line():
    grouped_instrumentation("android-ui", GROUPS, timeout=GROUP_TIMEOUT)
