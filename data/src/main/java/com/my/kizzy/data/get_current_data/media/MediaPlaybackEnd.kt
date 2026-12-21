package com.my.kizzy.data.get_current_data.media

import kotlin.math.ceil

private const val TRACK_END_GRACE_MS = 3_000L

/**
 * Returns a delay before rechecking the media session, zero for an expired sample,
 * or null when the player hasn't supplied a usable playback timeline.
 */
internal fun mediaPlaybackEndDelay(
    durationMs: Long,
    positionMs: Long,
    speed: Float,
    updatedAtMs: Long,
    nowMs: Long
): Long? {
    if (durationMs <= 0L || positionMs !in 0..durationMs ||
        !speed.isFinite() || speed <= 0f || updatedAtMs !in 1..nowMs
    ) return null

    // Android may cap the position at the duration and refresh the timestamp on read.
    if (positionMs == durationMs) return 0L

    // PlaybackState.lastPositionUpdateTime uses elapsedRealtime, not wall time.
    val remaining = (durationMs - positionMs).toDouble() / speed +
        TRACK_END_GRACE_MS - (nowMs - updatedAtMs)
    return ceil(remaining).toLong().coerceAtLeast(0L)
}
