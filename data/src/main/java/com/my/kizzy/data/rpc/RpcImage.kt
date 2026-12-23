/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * RpcImage.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.rpc

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.my.kizzy.domain.repository.KizzyRepository
import com.my.kizzy.preference.Prefs
import com.my.kizzy.data.utils.getAppInfo
import com.my.kizzy.data.utils.toBitmap
import com.my.kizzy.data.utils.toFile
import com.my.kizzy.data.utils.toSdkImageUrl
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private fun String.isUsableCachedImage(): Boolean {
    val image = removePrefix("mp:")
    if (!image.startsWith("attachments/") && !image.contains("/attachments/")) return true
    if (image.contains("attachments/9292992/299292/test.png")) return false
    val url = if (image.startsWith("https://") || image.startsWith("http://")) image
        else "https://media.discordapp.net/$image"
    val expiry = Uri.parse(url)
        .getQueryParameter("ex")?.toLongOrNull(16) ?: return false
    return expiry > System.currentTimeMillis() / 1000 + 300
}

sealed class RpcImage {
    abstract suspend fun resolveImage(repository: KizzyRepository): String?

    class FallbackImage(val candidates: List<RpcImage>) : RpcImage() {
        override suspend fun resolveImage(repository: KizzyRepository): String? {
            for (candidate in candidates) {
                val result = candidate.resolveImage(repository) ?: continue
                if (result.toSdkImageUrl().length in 1..300) return result
            }
            return null
        }
    }

    class DiscordImage(val image: String) : RpcImage() {
        override suspend fun resolveImage(repository: KizzyRepository): String {
            return "mp:${image}"
        }
    }

    class ExternalImage(val image: String) : RpcImage() {
        override suspend fun resolveImage(repository: KizzyRepository): String? {
            return repository.getImage(image)
        }
    }

    class ApplicationIcon(val packageName: String, private val context: Context) : RpcImage() {
        val data = Prefs[Prefs.SAVED_IMAGES, "{}"]
        private val savedImages: HashMap<String, String> = Json.decodeFromString(data)

        override suspend fun resolveImage(repository: KizzyRepository): String? {
            val cached = savedImages[packageName]?.takeIf { it.isUsableCachedImage() }
            return if (cached != null)
                cached
            else
                retrieveImageFromApi(packageName, context, repository)
        }

        private suspend fun retrieveImageFromApi(
            packageName: String,
            context: Context,
            repository: KizzyRepository,
        ): String? {
            val applicationInfo = context.getAppInfo(packageName)
            val bitmap = applicationInfo.toBitmap(context)
            val response = repository.uploadImage(bitmap.toFile(context, "image"))
            response?.let {
                savedImages[packageName] = it
                Prefs[Prefs.SAVED_IMAGES] = Json.encodeToString(savedImages)
            }
            return response
        }
    }

    class BitmapImage(
        private val context: Context,
        val bitmap: Bitmap?,
        private val packageName: String,
        val title: String,
    ) : RpcImage() {
        override suspend fun resolveImage(repository: KizzyRepository): String? {
            val data = Prefs[Prefs.SAVED_ARTWORK, "{}"]
            val schema = "${this.packageName}:${this.title}"
            val savedImages = Json.decodeFromString<HashMap<String, String>>(data)
            val cached = savedImages[schema]?.takeIf { it.isUsableCachedImage() }
            return if (cached != null)
                cached
            else {
                val result = repository.uploadImage(bitmap.toFile(this.context, "art"))
                result?.let {
                    savedImages[schema] = it
                    Prefs[Prefs.SAVED_ARTWORK] = Json.encodeToString(savedImages)
                }
                result
            }
        }
    }
}
