package com.moeketsifaso.ntsamaise

import org.junit.Assert.*
import org.junit.Test

class ObstacleHapticsTest {

    @Test
    fun aheadImmediateProducesUrgentWaveform() {
        val (timings, amplitudes) = ObstacleHaptics.getPattern(ObstacleDirection.AHEAD, ObstacleProximity.IMMEDIATE)
        assertEquals(6, timings.size)
        assertEquals(6, amplitudes.size)
        assertEquals(255, amplitudes[1])
        assertEquals(255, amplitudes[3])
        assertEquals(255, amplitudes[5])
    }

    @Test
    fun aheadNearProducesDoublePulse() {
        val (timings, amplitudes) = ObstacleHaptics.getPattern(ObstacleDirection.AHEAD, ObstacleProximity.NEAR)
        assertEquals(4, timings.size)
        assertEquals(4, amplitudes.size)
        assertEquals(180, amplitudes[1])
        assertEquals(180, amplitudes[3])
    }

    @Test
    fun leftDirectionProducesSustainedPulse() {
        val (timings, amplitudes) = ObstacleHaptics.getPattern(ObstacleDirection.LEFT, ObstacleProximity.NEAR)
        assertEquals(2, timings.size)
        assertEquals(260L, timings[1])
        assertEquals(180, amplitudes[1])
    }

    @Test
    fun rightDirectionProducesRapidDoubleTap() {
        val (timings, amplitudes) = ObstacleHaptics.getPattern(ObstacleDirection.RIGHT, ObstacleProximity.APPROACHING)
        assertEquals(4, timings.size)
        assertEquals(70L, timings[1])
        assertEquals(60L, timings[2])
        assertEquals(70L, timings[3])
        assertEquals(120, amplitudes[1])
    }
}
