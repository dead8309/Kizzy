package com.my.kizzy.data.get_current_data.media

import android.media.session.PlaybackState
import android.os.SystemClock
import com.my.kizzy.data.rpc.Timestamps

fun playbackTimestamps(playback: PlaybackState?, duration: Long): Timestamps? {
    if (playback?.state != PlaybackState.STATE_PLAYING || playback.position < 0) return null
    val now = SystemClock.elapsedRealtime()
    val updated = playback.lastPositionUpdateTime
    val elapsed = if (updated in 1..now) now - updated else 0L
    val speed = playback.playbackSpeed.takeIf { it.isFinite() && it > 0 } ?: 1f
    val position = (playback.position + (elapsed * speed).toLong()).coerceAtLeast(0)
        .let { if (duration > 0) it.coerceAtMost(duration) else it }
    val start = System.currentTimeMillis() - position
    return Timestamps(start = start, end = if (duration > 0) start + duration else null)
}

/** Discord activity type for video/streaming apps, otherwise music/audio. */
fun mediaActivityType(packageName: String?, appName: String?): Int {
    val identity = "${packageName.orEmpty()} ${appName.orEmpty()}".lowercase()
    if (listOf("music", "spotify", "soundcloud", "metrolist", "meld", "deezer", "tidal").any(identity::contains)) return 2
    return if (listOf("youtube", "twitch", "kick", "netflix", "disney", "vimeo", "peertube", "primevideo", "video").any(identity::contains)) 3 else 2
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
