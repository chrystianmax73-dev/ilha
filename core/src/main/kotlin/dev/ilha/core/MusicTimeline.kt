package dev.ilha.core

/** Where a paused song is in its goodbye: kept on the pill, folded small, a round button beside it, or gone. */
enum class MusicPhase { FIXED, COMPACT, BUTTON, GONE }

object MusicTimeline {
    const val FOLD_AFTER_MS = 3_500L
    const val BUTTON_AFTER_MS = 8_000L

    /**
     * What to show for a song that has been paused for [pausedForMs]. It stays on the pill for a moment, then
     * shrinks, then becomes a round button for [buttonForMs], then it is gone. Playing again starts over.
     */
    fun phase(pausedForMs: Long, buttonForMs: Long, buttonEnabled: Boolean = true): MusicPhase = when {
        pausedForMs < FOLD_AFTER_MS -> MusicPhase.FIXED
        pausedForMs < BUTTON_AFTER_MS -> MusicPhase.COMPACT
        !buttonEnabled -> MusicPhase.GONE
        pausedForMs < BUTTON_AFTER_MS + buttonForMs -> MusicPhase.BUTTON
        else -> MusicPhase.GONE
    }

    /**
     * Where the song is now, in milliseconds. The player reports a position and when it did so; playing moves it
     * on at [speed]. Paused (speed 0) it stays. Never past [durationMs] when that is known, never below zero.
     */
    fun positionMs(positionMs: Long, reportedAtMs: Long, speed: Float, nowMs: Long, durationMs: Long): Long {
        val moved = if (speed > 0f) ((nowMs - reportedAtMs) * speed).toLong() else 0L
        val pos = (positionMs + moved).coerceAtLeast(0L)
        return if (durationMs > 0) pos.coerceAtMost(durationMs) else pos
    }

    /** 0 to 1. Zero when the length is unknown, so a bar never shows a made-up place. */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    /** "3:07" for a position, or "-1:08" for time left. */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        return "%d:%02d".format(total / 60, total % 60)
    }
}
