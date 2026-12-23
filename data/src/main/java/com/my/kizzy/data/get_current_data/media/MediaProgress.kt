package com.my.kizzy.data.get_current_data.media

import android.media.session.PlaybackState
import android.os.SystemClock
import com.my.kizzy.data.rpc.Timestamps

fun playbackTimestamps(playback: PlaybackState?, duration: Long): Timestamps? {
    if (playback?.state != PlaybackState.STATE_PLAYING || duration <= 0 || playback.position < 0) return null
    val now = SystemClock.elapsedRealtime()
    val updated = playback.lastPositionUpdateTime
    val elapsed = if (updated in 1..now) now - updated else 0L
    val speed = playback.playbackSpeed.takeIf { it.isFinite() && it > 0 } ?: 1f
    val position = (playback.position + (elapsed * speed).toLong()).coerceIn(0, duration)
    val start = System.currentTimeMillis() - position
    return Timestamps(start = start, end = start + duration)
}

/** Preserve a paused position as text: Discord timestamps continue advancing. */
fun pausedMediaState(state: String?, playback: PlaybackState?): String? {
    if (playback?.state != PlaybackState.STATE_PAUSED || playback.position < 0L) return state
    val seconds = playback.position / 1000
    val position = if (seconds >= 3600) {
        "%d:%02d:%02d".format(seconds / 3600, (seconds / 60) % 60, seconds % 60)
    } else {
        "%d:%02d".format(seconds / 60, seconds % 60)
    }
    val paused = "Paused at $position"
    return if (state.isNullOrBlank()) paused else "$paused · $state"
}
