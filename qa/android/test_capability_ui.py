import pytest

from qa.android.capability_support import instrumentation


# The board, editing and mate cases took 175s together on a busy emulator.
# Leave room for installation inside the pytest and 240s suite deadlines.
@pytest.mark.timeout(220)
def test_board_accessibility_keyboard_animation_and_final_mate_line():
    classes = ["org.petero.droidfish." + name for name in
               ("BoardAccessibilityTest", "BoardAnimationTest", "MateAnalysisDisplayTest",
                "GameContinuityTest", "GameRecoveryTest", "PgnRecoveryTest", "MoveHistoryTest",
                "GameEditingTest")]
    receipt = instrumentation("android-ui", classes, timeout=200)
    expected = {
        (classes[0], name) for name in (
            "squaresSelectionLegalMovesAndFlip", "keyboardMovesFollowBothOrientations",
            "illegalMoveIsRejectedByController", "engineTurnHasNoMoveActions",
            "oneTouchAndPromotionUseExistingMoveFlow", "firstLayoutAndResizeExposeBoundsBeforeDraw",
            "captureAndMateAreAnnounced")
    }
    expected |= {(classes[1], "completedMoveHasNoStaleAnimationFrame"),
                 (classes[2], "finalMateLineReachesTheScreen"),
                 (classes[3], "editorRecreationKeepsInvalidDraftAndTool"),
                 (classes[4], "pausedRestorePreservesExactElapsedTime"),
                 (classes[4], "laterReplySupersedesOnlyItsOwnSnapshot"),
                 (classes[4], "missingOrTruncatedCacheFallsBackToLastGoodPause"),
                 (classes[5], "canceledPickersDoNotChangeFileGameOrSaveHash"),
                 (classes[5], "providerFailureOffersNewDestinationWithoutChangingGame"),
                 (classes[5], "failedLocalSaveReturnsToBoardWithCopyAction")}
    expected |= {(classes[6], name) for name in (
        "browseAndActivateRepeatedMovesInDifferentBranches", "tabReturnsAndRebuildKeepsUnplayedCursor",
        "longScoreStaysAboveAnalysisAndEmptyGameHasNoTargets", "onlyRenderedMovesAreActionableAndOldActionsExpire",
        "blackStartAndNestedRepliesHaveTheirOwnMoveNumbers", "wrappedMoveOnlyRespondsOnItsGlyphs")}
    expected |= {(classes[7], name) for name in (
        "invalidAnnotationKeepsDraftAndSaveUpdatesOnlySelectedMove", "cancelBackAndChangedSelectionDiscardDraft",
        "bothBoardMenusCanReorderTheSameRepeatedMove", "deleteRequiresCurrentTargetAndPreservesOtherLines",
        "keyboardHeightChangesKeepAFieldAndBothActionsReachable",
        "startingPositionHasOneGameCommentAndNoMoveAnnotation", "accessibilityHoldOnAnotherMoveNamesBoardSelection",
        "shortcutEditsSelectionWhileKeyboardBrowsesAnotherLine", "nestedForkStillNamesTheEarlierBranch")}
    assert expected == {(c["classname"], c["name"]) for c in receipt["cases"]}
