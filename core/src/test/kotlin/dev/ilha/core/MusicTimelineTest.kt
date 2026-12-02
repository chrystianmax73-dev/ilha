package dev.ilha.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MusicTimelineTest {
    private val buttonFor = 180_000L

    @Test fun staysFixedAtFirst() = assertEquals(MusicPhase.FIXED, MusicTimeline.phase(1_000, buttonFor))

    @Test fun foldsToCompact() {
        assertEquals(MusicPhase.COMPACT, MusicTimeline.phase(3_500, buttonFor))
        assertEquals(MusicPhase.COMPACT, MusicTimeline.phase(7_999, buttonFor))
    }

    @Test fun thenBecomesAButton() {
        assertEquals(MusicPhase.BUTTON, MusicTimeline.phase(8_000, buttonFor))
        assertEquals(MusicPhase.BUTTON, MusicTimeline.phase(8_000 + buttonFor - 1, buttonFor))
    }

    @Test fun thenGoes() = assertEquals(MusicPhase.GONE, MusicTimeline.phase(8_000 + buttonFor, buttonFor))

    @Test fun noButtonWhenTurnedOff() {
        assertEquals(MusicPhase.COMPACT, MusicTimeline.phase(5_000, buttonFor, buttonEnabled = false))
        assertEquals(MusicPhase.GONE, MusicTimeline.phase(9_000, buttonFor, buttonEnabled = false))
    }

    @Test fun positionMovesWhilePlaying() =
        assertEquals(40_000L, MusicTimeline.positionMs(30_000, reportedAtMs = 1_000, speed = 1f, nowMs = 11_000, durationMs = 200_000))

    @Test fun positionStaysWhilePaused() =
        assertEquals(30_000L, MusicTimeline.positionMs(30_000, 1_000, 0f, 90_000, 200_000))

    @Test fun positionNeverPassesTheEndOrGoesNegative() {
        assertEquals(200_000L, MusicTimeline.positionMs(199_000, 0, 1f, 60_000, 200_000))
        assertEquals(0L, MusicTimeline.positionMs(-500, 0, 0f, 0, 200_000))
    }

    @Test fun positionFollowsSpeed() =
        assertEquals(20_000L, MusicTimeline.positionMs(10_000, 0, 2f, 5_000, 0))

    @Test fun fractionIsClampedAndZeroWithoutLength() {
        assertEquals(.5f, MusicTimeline.fraction(100, 200))
        assertEquals(1f, MusicTimeline.fraction(500, 200))
        assertEquals(0f, MusicTimeline.fraction(100, 0))
    }

    @Test fun formatsTime() {
        assertEquals("3:07", MusicTimeline.clock(187_000))
        assertEquals("0:05", MusicTimeline.clock(5_400))
        assertEquals("0:00", MusicTimeline.clock(-3))
    }
}
