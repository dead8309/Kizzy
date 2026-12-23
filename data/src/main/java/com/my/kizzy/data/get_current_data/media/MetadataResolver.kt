/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * MetadataResolver.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.get_current_data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.net.Uri
import com.my.kizzy.data.rpc.RpcImage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class MetadataResolver @Inject constructor(@ApplicationContext private val context: Context) {
    private val artUriKeys = listOf(
        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
        MediaMetadata.METADATA_KEY_ART_URI,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
    )

    fun getCoverArtUrl(metadata: MediaMetadata): String? = listOf(
        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
        MediaMetadata.METADATA_KEY_ART_URI,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
    ).asSequence().mapNotNull { metadata.getString(it) }
        .firstOrNull { it.startsWith("https://", ignoreCase = true) }

    fun getCoverArt(metadata: MediaMetadata): Bitmap? {
        val bitmap = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART,
            MediaMetadata.METADATA_KEY_ART,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON
        ).firstNotNullOfOrNull { metadata.getBitmap(it) }
        if (bitmap != null) return bitmap

        return artUriKeys.asSequence().mapNotNull { metadata.getString(it) }
            .mapNotNull { value ->
                val uri = Uri.parse(value)
                if (uri.scheme != "content" && uri.scheme != "android.resource") return@mapNotNull null
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }.firstOrNull()
    }

    fun getCoverImage(metadata: MediaMetadata, packageName: String, title: String): RpcImage? {
        val bitmap = getCoverArt(metadata)
        val url = getCoverArtUrl(metadata)
        val candidates = listOfNotNull(
            bitmap?.let {
                RpcImage.BitmapImage(
                    context, it, packageName,
                    "${getAlbumArtists(metadata)}|${getAlbum(metadata) ?: "unknown"}|$title"
                )
            },
            url?.let { RpcImage.ExternalImage(it) }
        )
        return when (candidates.size) {
            0 -> null
            1 -> candidates.first()
            else -> RpcImage.FallbackImage(candidates)
        }
    }

    fun getArtistOrAuthor(metadata: MediaMetadata): String? {
        return if (!metadata.getString(MediaMetadata.METADATA_KEY_ARTIST).isNullOrEmpty()) metadata.getString(
            MediaMetadata.METADATA_KEY_ARTIST
        ) else if (!metadata.getString(MediaMetadata.METADATA_KEY_AUTHOR).isNullOrEmpty()) metadata.getString(
            MediaMetadata.METADATA_KEY_AUTHOR
        ) else null
    }

    fun getAlbum(metadata: MediaMetadata): String? {
        return if (!metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).isNullOrEmpty()) metadata.getString(
            MediaMetadata.METADATA_KEY_ALBUM
        ) else null
    }

    fun getAlbumArtists(metadata: MediaMetadata): String? {
        return if (!metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).isNullOrEmpty()) metadata.getString(
            MediaMetadata.METADATA_KEY_ALBUM_ARTIST
        ) else getArtistOrAuthor(metadata)
    }
}
