package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChargingTrackerTest {
    @Test fun firstReadingIsNotAnEvent() = assertFalse(ChargingTracker().update(true))

    @Test fun plugInFiresOnce() {
        val t = ChargingTracker()
        t.update(false)
        assertTrue(t.update(true))
        assertFalse(t.update(true))
    }

    @Test fun unplugAndPlugAgainFiresAgain() {
        val t = ChargingTracker()
        t.update(false); t.update(true); t.update(false)
        assertTrue(t.update(true))
    }
}
