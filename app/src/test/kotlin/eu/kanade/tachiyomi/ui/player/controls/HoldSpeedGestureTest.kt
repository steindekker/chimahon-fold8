package eu.kanade.tachiyomi.ui.player.controls

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HoldSpeedGestureTest {

    @Test
    fun `right half activates hold 2x speed`() {
        assertTrue(isRightSideHoldZone(x = 500f, width = 1000))
        assertTrue(isRightSideHoldZone(x = 999f, width = 1000))
    }

    @Test
    fun `left half and invalid width do not activate hold 2x speed`() {
        assertFalse(isRightSideHoldZone(x = 499.9f, width = 1000))
        assertFalse(isRightSideHoldZone(x = 0f, width = 1000))
        assertFalse(isRightSideHoldZone(x = 100f, width = 0))
    }

    @Test
    fun `double tap seek continuation only chains on the same side`() {
        // After rewinding on the left, pressing right must NOT chain a forward skip
        assertFalse(shouldContinueDoubleTapSeek(isSeekingForwards = false, x = 800f, width = 1000))
        assertTrue(shouldContinueDoubleTapSeek(isSeekingForwards = false, x = 200f, width = 1000))

        // After seeking forward on the right, pressing left must NOT chain a rewind
        assertFalse(shouldContinueDoubleTapSeek(isSeekingForwards = true, x = 200f, width = 1000))
        assertTrue(shouldContinueDoubleTapSeek(isSeekingForwards = true, x = 800f, width = 1000))

        // Center never chains
        assertFalse(shouldContinueDoubleTapSeek(isSeekingForwards = false, x = 500f, width = 1000))
        assertFalse(shouldContinueDoubleTapSeek(isSeekingForwards = true, x = 500f, width = 1000))
    }
}
