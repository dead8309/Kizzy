package com.my.kizzy.data.get_current_data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaPlaybackEndTest {
    @Test fun accountsForTimeSinceLastPositionUpdate() {
        assertEquals(4_000L, mediaPlaybackEndDelay(10_000, 8_000, 1f, 1_000, 2_000))
    }

    @Test fun leavesGraceForNormalTrackTransitions() {
        assertEquals(3_000L, mediaPlaybackEndDelay(10_000, 9_000, 1f, 1_000, 2_000))
        assertEquals(1L, mediaPlaybackEndDelay(10_000, 9_000, 1f, 1_000, 4_999))
        assertEquals(0L, mediaPlaybackEndDelay(10_000, 9_000, 1f, 1_000, 5_000))
    }

    @Test fun accountsForPlaybackSpeed() {
        assertEquals(4_000L, mediaPlaybackEndDelay(10_000, 8_000, 2f, 1_000, 1_000))
        assertEquals(7_000L, mediaPlaybackEndDelay(10_000, 8_000, .5f, 1_000, 1_000))
    }

    @Test fun acceptsAnEndPositionReportedWhileStillPlaying() {
        assertEquals(0L, mediaPlaybackEndDelay(10_000, 10_000, 1f, 5_000, 5_000))
    }

    @Test fun skipsLiveMediaAndInvalidPositions() {
        assertNull(mediaPlaybackEndDelay(0, 0, 1f, 1_000, 1_000))
        assertNull(mediaPlaybackEndDelay(10_000, -1, 1f, 1_000, 1_000))
        assertNull(mediaPlaybackEndDelay(10_000, 10_001, 1f, 1_000, 1_000))
    }

    @Test fun skipsUnreliablePlaybackTimestampsAndSpeeds() {
        assertNull(mediaPlaybackEndDelay(10_000, 0, 1f, 0, 1_000))
        assertNull(mediaPlaybackEndDelay(10_000, 0, 1f, 2_000, 1_000))
        assertNull(mediaPlaybackEndDelay(10_000, 0, 0f, 1_000, 1_000))
        assertNull(mediaPlaybackEndDelay(10_000, 0, Float.NaN, 1_000, 1_000))
    }
}
