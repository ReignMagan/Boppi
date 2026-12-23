package com.boppi.app.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class RoomTimelineTest {
    private val frame = RoomFrame("room","entry","track","path","Title","Artist",10_000,
        2_000,100_000,true,1,95_000,true,50)
    @Test fun playingUsesServerClockOffset() { assertEquals(5_000, targetPosition(frame, 8_000)) }
    @Test fun pausedDoesNotAdvance() { assertEquals(2_000, targetPosition(frame.copy(playing=false), 80_000)) }
    @Test fun positionClampsToDuration() { assertEquals(10_000, targetPosition(frame, 90_000)) }
    @Test fun uncertainFutureAnchorNeverRewinds() { assertEquals(2_000, targetPosition(frame, 1_000)) }
    @Test fun pausedPositionStillClampsToDuration() { assertEquals(10_000, targetPosition(frame.copy(playing=false, positionMs=15_000), 1_000)) }
    @Test fun roomClockUsesMonotonicElapsedTime() {
        val clock = com.boppi.app.data.RoomClock(1_000_000, 50)
        assertEquals(1_000_100, clock.serverNowMs(100))
    }
}
