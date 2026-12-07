package com.spincyclecast.hub.storage

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchProgressTest {

    private fun progress(furthest: Int, duration: Int) = WatchProgress("v", furthest, duration, Instant.EPOCH)

    @Test
    fun `a video is watched from 90 percent, and partly watched below it`() {
        assertTrue(progress(furthest = 540, duration = 600).watched)
        assertFalse(progress(furthest = 539, duration = 600).watched)
        assertTrue(progress(furthest = 539, duration = 600).partlyWatched)
    }

    @Test
    fun `a video with no known length is never watched`() {
        assertFalse(progress(furthest = 0, duration = 0).watched)
        assertFalse(progress(furthest = 0, duration = 0).partlyWatched)
    }

    @Test
    fun `playing it next takes the time left when partly watched, and all of it otherwise`() {
        assertEquals(200, progress(furthest = 400, duration = 600).secondsToPlay)
        assertEquals(600, progress(furthest = 580, duration = 600).secondsToPlay)
        assertEquals(600, progress(furthest = 0, duration = 600).secondsToPlay)
    }
}
