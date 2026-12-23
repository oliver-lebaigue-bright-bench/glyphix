package com.glyphix.app.logic.smartcapture

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.abs

class SmartCapturePlaybackEngine(
    private val pushFrameCallback: (FloatArray) -> Unit
) {
    @Volatile private var isPlaying = false
    @Volatile private var currentSequence: SongVisualSequence? = null

    private var timestamps = LongArray(0)

    // Time tracking
    private var playbackStartTimeMs: Long = 0
    private var startOffsetMs: Long = 0

    private val handler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isPlaying) return
            tick()
            handler.postDelayed(this, 16)
        }
    }

    fun start(sequence: SongVisualSequence, startPositionMs: Long) {
        val sameSequence = currentSequence === sequence
        if (!sameSequence) {
            timestamps = sequence.frames.map { it.timestampMs }.toLongArray()
            currentSequence = sequence
        }
        val now = SystemClock.elapsedRealtime()
        if (!isPlaying || !sameSequence) {
            startOffsetMs = startPositionMs
            playbackStartTimeMs = now
            isPlaying = true
            handler.removeCallbacks(tickRunnable)
            handler.post(tickRunnable)
        } else {
            // Only re-anchor if external media position drifted meaningfully (avoids 250ms poll jitter)
            val estimatedPos = startOffsetMs + (now - playbackStartTimeMs)
            if (abs(estimatedPos - startPositionMs) > 180L) {
                startOffsetMs = startPositionMs
                playbackStartTimeMs = now
            }
        }
    }

    fun updatePosition(positionMs: Long) {
        startOffsetMs = positionMs
        playbackStartTimeMs = SystemClock.elapsedRealtime()
    }

    fun pause() {
        isPlaying = false
        handler.removeCallbacks(tickRunnable)
    }

    fun stop() {
        isPlaying = false
        currentSequence = null
        handler.removeCallbacks(tickRunnable)
    }

    private fun tick() {
        val seq = currentSequence ?: return

        val elapsedSinceStart = SystemClock.elapsedRealtime() - playbackStartTimeMs
        val currentPositionMs = startOffsetMs + elapsedSinceStart

        if (currentPositionMs > seq.durationMs) {
            stop()
            return
        }

        val frames = seq.frames
        if (frames.isEmpty()) return
        val found = SmartSourceRules.frameIndex(timestamps, currentPositionMs)
        if (found >= 0) pushFrameCallback(frames[found].getIntensitiesArray())
    }
}
