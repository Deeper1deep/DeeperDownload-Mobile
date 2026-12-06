package com.deeper.download.core

/** Pure helpers for the built-in player (no Android types, so they are unit-tested). */
object PlaybackLogic {
    /** Speeds offered in the speed menu. */
    val SPEEDS: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    /** A saved position is only reused when it is worth resuming: not the first seconds, not the last seconds. */
    fun resumeStartMs(positionMs: Long, durationMs: Long): Long {
        if (positionMs < 5_000L) return 0L
        if (durationMs > 0L && positionMs > durationMs - 8_000L) return 0L
        return positionMs
    }

    /** Short files are not remembered (clips, sounds). */
    fun shouldRemember(durationMs: Long): Boolean = durationMs >= 60_000L

    /** Seeks by [deltaMs] and keeps the result inside the file. */
    fun seekTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val target = positionMs + deltaMs
        val upper = if (durationMs > 0L) durationMs else Long.MAX_VALUE
        return target.coerceIn(0L, upper)
    }

    /** 3:05 or 1:02:09. */
    fun clock(ms: Long): String {
        val total = (if (ms < 0L) 0L else ms) / 1000L
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        return if (h > 0L) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
    }

    /** "1x", "1.5x", "0.75x". */
    fun speedLabel(speed: Float): String {
        val text = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()
        return text + "x"
    }

    /** The next speed in [SPEEDS] after [current] (wraps to the first). */
    fun nextSpeed(current: Float): Float {
        val index = SPEEDS.indexOfFirst { it > current + 0.001f }
        return if (index < 0) SPEEDS.first() else SPEEDS[index]
    }

    /** Value of a swipe: a fraction of the full range changed by dragging [dragPx] over a view [rangePx] tall. */
    fun swipeFraction(dragPx: Float, rangePx: Float): Float =
        if (rangePx <= 0f) 0f else (dragPx / rangePx)

    /** Whether a file can be played by the built-in player. */
    fun isPlayable(category: FileCategory): Boolean = category == FileCategory.VIDEO || category == FileCategory.AUDIO
}
