/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * GetCurrentlyPlayingMedia.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.get_current_data.media

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import com.blankj.utilcode.util.AppUtils
import com.my.kizzy.data.rpc.CommonRpc
import com.my.kizzy.data.rpc.Constants.LEGACY_APPLICATION_ID
import com.my.kizzy.data.rpc.Timestamps
import com.my.kizzy.data.rpc.RpcImage
import com.my.kizzy.preference.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.math.ceil

class GetCurrentPlayingMedia @Inject constructor(
    private val metadataResolver: MetadataResolver,
    private val componentName: ComponentName,
    @ApplicationContext private val context: Context
) {
    object Assets {
        val PLAY = "app-assets/$LEGACY_APPLICATION_ID/1300361266212241430.png";
        val PAUSE = "app-assets/$LEGACY_APPLICATION_ID/1300361619490209802.png";
        val STOP = "app-assets/$LEGACY_APPLICATION_ID/1300361702621188160.png";
    }

    private fun getPlaybackStateIcon(playbackState: Int): RpcImage {
        return when (playbackState) {
            PlaybackState.STATE_PLAYING -> RpcImage.DiscordImage(Assets.PLAY)
            PlaybackState.STATE_PAUSED -> RpcImage.DiscordImage(Assets.PAUSE)
            PlaybackState.STATE_STOPPED -> RpcImage.DiscordImage(Assets.STOP)
            else -> RpcImage.DiscordImage(Assets.PAUSE)
        }
    }

    operator fun invoke(onTrackEndCheck: (delayMs: Long) -> Unit = {}): CommonRpc {
        var largeIcon: RpcImage? = null
        var smallIcon: RpcImage? = null
        var smallText: String? = null
        var timestamps: Timestamps? = null
        val mediaSessionManager =
            context.getSystemService(Service.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val sessions = mediaSessionManager.getActiveSessions(componentName)
        for (mediaController in sessions) {
            // If the app is not enabled for media rpc, skip it
            if (!Prefs.isMediaAppEnabled(mediaController.packageName)) {
                continue
            }

            val playback = mediaController.playbackState
            val hideWhenIdle = Prefs[Prefs.MEDIA_RPC_HIDE_ON_PAUSE, false]
            if (
                hideWhenIdle &&
                (
                    playback?.state == PlaybackState.STATE_PAUSED ||
                    playback?.state == PlaybackState.STATE_STOPPED
                )
            ) {
                continue
            }

            val metadata = mediaController.metadata
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)
            if (hideWhenIdle && title != null && duration != null &&
                playback?.state == PlaybackState.STATE_PLAYING
            ) {
                when (
                    val delayMs = mediaPlaybackEndDelay(
                        durationMs=duration,
                        positionMs=playback.position,
                        speed=playback.playbackSpeed,
                        updatedAtMs=playback.lastPositionUpdateTime,
                        nowMs=SystemClock.elapsedRealtime()
                    )
                ) {
                    // NOTE: no timeline
                    null -> Unit
                    // NOTE: SKIP expired track
                    0L -> continue
                    // NOTE: schedule recheck
                    else -> onTrackEndCheck(delayMs)
                }
            }

            val appName = AppUtils.getAppName(mediaController.packageName)
            val author =
                if (Prefs[Prefs.MEDIA_RPC_ARTIST_NAME, false])
                metadata?.let { metadataResolver.getArtistOrAuthor(it) }
                else null
            val album =
                if (Prefs[Prefs.MEDIA_RPC_ALBUM_NAME, false])
                metadata?.let { metadataResolver.getAlbum(it) }
                else null
            val bitmap = metadata?.let { metadataResolver.getCoverArt(it) }
            duration?.let {
                if (it != 0L && mediaController.playbackState?.state == PlaybackState.STATE_PLAYING) timestamps = Timestamps(
                    end = System.currentTimeMillis() + duration - (mediaController.playbackState?.position ?: 0L),
                    start = System.currentTimeMillis() - (mediaController.playbackState?.position ?: 0L)
                )
            }
            if (title != null) {
                largeIcon =
                    if (Prefs[Prefs.MEDIA_RPC_APP_ICON, false]) RpcImage.ApplicationIcon(
                        mediaController.packageName, context
                    ) else null
                if (bitmap != null) {
                    smallIcon = largeIcon
                    smallText = appName
                    largeIcon = RpcImage.BitmapImage(
                        context = context,
                        bitmap = bitmap,
                        packageName = mediaController.packageName,
                        // <Main artist>|<Album>|<Title>
                        title = "${metadata.let { metadataResolver.getAlbumArtists(it) }}|${metadata.let { metadataResolver.getAlbum(it) }?: "unknown"}|${title}"
                    )
                }

                if (Prefs[Prefs.MEDIA_RPC_SHOW_PLAYBACK_STATE, false]) {
                    smallIcon = getPlaybackStateIcon(mediaController.playbackState?.state ?: PlaybackState.STATE_PAUSED)
                    smallText = null
                }

                return if (Prefs[Prefs.MEDIA_RPC_SHOW_SONG_AS_TITLE, false]) {
                    CommonRpc(
                        name = title,
                        details = author,
                        state = album,
                        largeImage = largeIcon,
                        smallImage = smallIcon,
                        largeText = appName,
                        smallText = smallText,
                        packageName = "$title::${mediaController.packageName}",
                        time = timestamps.takeIf { it != null }
                    )
                } else {
                    CommonRpc(
                        name = appName,
                        details = title,
                        state = author,
                        largeImage = largeIcon,
                        smallImage = smallIcon,
                        largeText = album,
                        smallText = smallText,
                        packageName = "$title::${mediaController.packageName}",
                        time = timestamps.takeIf { it != null }
                    )
                }
            }
        }
        return CommonRpc()
    }
}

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
