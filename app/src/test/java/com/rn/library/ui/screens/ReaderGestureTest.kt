package com.rn.library.ui.screens

import org.junit.Assert.*
import org.junit.Test

class ReaderGestureTest {
    private val reader = ReaderAppearance(
        "sepia", "Roboto", 16f, 1.2f, 16f, -1f, "auto", "slide", "normal",
        hyphenation = false, rtl = false, fitWidth = false, extra = ReaderExtras()
    )

    @Test fun standardAndInvertedVolumeButtonsHaveOppositeDirections() {
        assertTrue(reader.volumeForward(volumeDown = false))
        assertFalse(reader.volumeForward(volumeDown = true))
        val inverted = reader.withKeyMode("inverted")
        assertFalse(inverted.volumeForward(volumeDown = false))
        assertTrue(inverted.volumeForward(volumeDown = true))
    }

    @Test fun disablingAndReenablingKeysDoesNotChangeOtherNavigation() {
        val disabled = reader.withKeyMode("inverted").withKeyMode("off")
        assertEquals("off", disabled.keyMode)
        assertFalse(disabled.extra.keysEnabled)
        assertEquals("inverted", disabled.volumeKeys)
        assertEquals(reader, disabled.withKeyMode("normal"))
    }

    @Test fun animationTimeIsProportionalToRemainingDistance() {
        assertEquals(400, reader.extra.duration)
        assertEquals(350, remainingTurnMillis(VERTICAL_TURN_MS, 1f))
        assertEquals(400, remainingTurnMillis(400, 1f))
        assertEquals(200, remainingTurnMillis(400, .5f))
        assertEquals(100, remainingTurnMillis(400, .05f))
        assertEquals(0, remainingTurnMillis(400, 0f))
        assertEquals(120, remainingTurnMillis(240, .5f))
    }

    @Test fun bottomCounterCyclesThroughAllFormatsAndBackFromHidden() {
        val pages = reader.extra.cycleCounter()
        assertTrue(pages.counter)
        assertEquals("pages", pages.counterFormat)
        val both = pages.cycleCounter()
        assertEquals("both", both.counterFormat)
        val hidden = both.cycleCounter()
        assertFalse(hidden.counter)
        assertEquals(reader.extra, hidden.cycleCounter())
    }

    @Test fun slowDragNeedsQuarterPage() {
        assertFalse(shouldCompleteTurn(-99f, 0f, 400f))
        assertTrue(shouldCompleteTurn(-100f, 0f, 400f))
        assertTrue(shouldCompleteTurn(100f, 0f, 400f))
    }
    @Test fun fastSwipeCompletesAndReverseFlingCancels() {
        assertTrue(shouldCompleteTurn(-20f, -1000f, 400f))
        assertFalse(shouldCompleteTurn(-200f, 1000f, 400f))
        assertFalse(shouldCompleteTurn(200f, -1000f, 400f))
    }
    @Test fun zeroDistanceNeverTurns() {
        assertFalse(shouldCompleteTurn(0f, 1000f, 400f))
        assertFalse(shouldCompleteTurn(50f, 1000f, 0f))
    }
}
