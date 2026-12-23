/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * GetCurrentPlayingMediaAll.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.get_current_data.media

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import com.blankj.utilcode.util.AppUtils
import com.my.kizzy.data.rpc.Constants.LEGACY_APPLICATION_ID
import com.my.kizzy.data.rpc.RpcImage
import com.my.kizzy.data.rpc.Timestamps
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class GetCurrentPlayingMediaAll @Inject constructor(
    private val metadataResolver: MetadataResolver,
    @ApplicationContext private val context: Context
) {
    object Assets {
        val PLAY = "app-assets/$LEGACY_APPLICATION_ID/1300361266212241430.png"
        val PAUSE = "app-assets/$LEGACY_APPLICATION_ID/1300361619490209802.png"
        val STOP = "app-assets/$LEGACY_APPLICATION_ID/1300361702621188160.png"
    }

    private fun getPlaybackStateIcon(playbackState: Int): RpcImage {
        return when (playbackState) {
            PlaybackState.STATE_PLAYING -> RpcImage.DiscordImage(Assets.PLAY)
            PlaybackState.STATE_PAUSED -> RpcImage.DiscordImage(Assets.PAUSE)
            PlaybackState.STATE_STOPPED -> RpcImage.DiscordImage(Assets.STOP)
            else -> RpcImage.DiscordImage(Assets.PAUSE)
        }
    }

    operator fun invoke(
        controller: MediaController,
        metadata: MediaMetadata
    ): RichMediaMetadata? {
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null
        val packageName = controller.packageName
        val playback = controller.playbackState
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val position = playback?.position
        val playbackState = playback?.state

        val timestamps = playbackTimestamps(playback, duration)

        val album = metadataResolver.getAlbum(metadata)
        val coverArt = metadataResolver.getCoverArtUrl(metadata)?.let { RpcImage.ExternalImage(it) }
            ?: metadataResolver.getCoverArt(metadata)?.let { bitmap ->
            RpcImage.BitmapImage(
                context = context,
                bitmap = bitmap,
                packageName = packageName,
                title = "${metadataResolver.getAlbumArtists(metadata)}|${album ?: "unknown"}|$title"
            )
        }

        return RichMediaMetadata(
            appName = AppUtils.getAppName(packageName),
            packageName = packageName,
            title = title,
            artist = metadataResolver.getArtistOrAuthor(metadata),
            album = album,
            coverArt = coverArt,
            appIcon = RpcImage.ApplicationIcon(packageName, context),
            playbackStateIcon = getPlaybackStateIcon(playbackState ?: PlaybackState.STATE_PAUSED),
            playbackState = playbackState,
            duration = duration,
            position = position,
            pausedState = pausedMediaState(null, playback),
            timestamps = timestamps
        )
    }
}

data class RichMediaMetadata(
    val appName: String? = null,
    val packageName: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverArt: RpcImage? = null,
    val appIcon: RpcImage? = null,
    val playbackStateIcon: RpcImage? = null,
    val playbackState: Int? = null,
    val duration: Long? = null,
    val position: Long? = null,
    val pausedState: String? = null,
    val timestamps: Timestamps? = null,
)
