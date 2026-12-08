package com.moeketsifaso.ntsamaise

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Directional and urgency-modulated haptic vibration feedback for navigation obstacles.
 * Ahead: distinct double-pulse or rapid triple-pulse for immediate hazard.
 * Left: long single pulse.
 * Right: rapid double-tap.
 * Throttled to prevent continuous vibration.
 */
internal class ObstacleHaptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var lastVibrateTime = 0L
    private var lastDirection: ObstacleDirection? = null
    private var lastProximity: ObstacleProximity? = null

    fun vibrate(direction: ObstacleDirection, proximity: ObstacleProximity, now: Long = System.currentTimeMillis()) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return

        val minInterval = when (proximity) {
            ObstacleProximity.IMMEDIATE -> 1_200L
            ObstacleProximity.NEAR -> 2_200L
            ObstacleProximity.APPROACHING -> 4_000L
        }

        val urgencyIncreased = lastProximity != null && proximity.ordinal < lastProximity!!.ordinal
        val directionChanged = lastDirection != null && direction != lastDirection

        if (!urgencyIncreased && !directionChanged && (now - lastVibrateTime < minInterval)) {
            return
        }

        lastVibrateTime = now
        lastDirection = direction
        lastProximity = proximity

        val (timings, amplitudes) = getPattern(direction, proximity)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
                vib.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(timings, -1)
            }
        } catch (_: Exception) {
            // Graceful fallback if device vibration service fails
        }
    }

    fun cancel() {
        try {
            vibrator?.cancel()
        } catch (_: Exception) {}
        lastVibrateTime = 0L
        lastDirection = null
        lastProximity = null
    }

    companion object {
        fun getPattern(direction: ObstacleDirection, proximity: ObstacleProximity): Pair<LongArray, IntArray> {
            val baseAmp = when (proximity) {
                ObstacleProximity.IMMEDIATE -> 255
                ObstacleProximity.NEAR -> 180
                ObstacleProximity.APPROACHING -> 120
            }

            return when (direction) {
                ObstacleDirection.AHEAD -> {
                    if (proximity == ObstacleProximity.IMMEDIATE) {
                        // Urgent rapid triple pulse: buzz-pause-buzz-pause-buzz
                        Pair(
                            longArrayOf(0, 140, 70, 140, 70, 180),
                            intArrayOf(0, 255, 0, 255, 0, 255)
                        )
                    } else {
                        // Steady double pulse
                        Pair(
                            longArrayOf(0, 130, 90, 130),
                            intArrayOf(0, baseAmp, 0, baseAmp)
                        )
                    }
                }
                ObstacleDirection.LEFT -> {
                    // Distinct single sustained pulse
                    Pair(
                        longArrayOf(0, 260),
                        intArrayOf(0, baseAmp)
                    )
                }
                ObstacleDirection.RIGHT -> {
                    // Quick double tap
                    Pair(
                        longArrayOf(0, 70, 60, 70),
                        intArrayOf(0, baseAmp, 0, baseAmp)
                    )
                }
            }
        }
    }
}
