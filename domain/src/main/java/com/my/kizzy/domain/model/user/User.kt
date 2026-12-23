/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * User.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.domain.model.user

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Immutable
data class User(
    @SerialName("bio")
    val bio: String? = "",
    @SerialName("nitro")
    val nitro: Boolean? = false,
    @SerialName("accent_color")
    val accentColor: Int? = null,
    @SerialName("avatar")
    val avatar: String? = null,
    @SerialName("avatar_decoration")
    val avatarDecoration: String? = null,
    @SerialName("badges")
    val badges: List<Badge>? = null,
    @SerialName("banner")
    val banner: String? = null,
    @SerialName("banner_color")
    val bannerColor: String? = null,
    @SerialName("discriminator")
    val discriminator: String? = null,
    @SerialName("id")
    val id: String? = null,
    @SerialName("public_flags")
    val publicFlags: Int? = null,
    @SerialName("username")
    val username: String? = null,
    @SerialName("special")
    val special: String? = null,
    @SerialName("verified")
    val verified: Boolean = false,
    @SerialName("global_name")
val globalName: String? = null
) {
    fun getAvatarImage(): String {
        val avatarHash = avatar?.takeIf { it.isNotBlank() && it != "null" }
        if (avatarHash != null) {
            val extension = if (avatarHash.startsWith("a_")) "gif" else "png"
            return "$DISCORD_CDN/avatars/$id/$avatarHash.$extension?size=512"
        }
        val fallbackIndex = runCatching {
            ((id?.toLongOrNull() ?: 0L) shr 22) % 6
        }.getOrDefault(0L).toInt()
        return "$DISCORD_CDN/embed/avatars/$fallbackIndex.png"
    }
    fun getBannerImage(): String? {
        if (banner.isNullOrEmpty()) return null
        return if (banner.startsWith("a_"))
            "$DISCORD_CDN/banners/${id}/${banner}.gif?size=480"
        else
            "$DISCORD_CDN/banners/${id}/${banner}.png?size=480"
    }
}

private const val DISCORD_CDN = "https://cdn.discordapp.com"