/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * KizzyRPC.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.rpc

import com.my.kizzy.data.discord.DiscordPresencePayload
import com.my.kizzy.data.discord.DiscordSocialManager
import com.my.kizzy.data.utils.toSdkImageUrl
import com.my.kizzy.domain.interfaces.Logger
import com.my.kizzy.domain.repository.KizzyRepository
import com.my.kizzy.preference.Prefs
import com.my.kizzy.preference.Prefs.CUSTOM_ACTIVITY_TYPE
import java.net.URI

class KizzyRPC(
    private val kizzyRepository: KizzyRepository,
    private val discordSocialManager: DiscordSocialManager,
    private val logger: Logger,
) {
    private var activityName: String? = null
    private var applicationIdNumber =
        Prefs[Prefs.CUSTOM_ACTIVITY_APPLICATION_ID, Constants.APPLICATION_ID]
    private var details: String? = null
    private var state: String? = null
    private var partyCurrent: Int? = null
    private var partyMax: Int? = null
    private var largeImage: RpcImage? = null
    private var smallImage: RpcImage? = null
    private var largeText: String? = null
    private var smallText: String? = null
    private var status: String? = null
    private var startTimestamps: Long? = null
    private var stopTimestamps: Long? = null
    private var type: Int = 0
    private var platform: String? = null
    private val buttons = arrayOfNulls<String>(2)
    private val buttonUrl = arrayOfNulls<String>(2)
    private var url: String? = null

    @Volatile
    private var running = false

    fun closeRPC() {
        running = false
        discordSocialManager.clearPresence()
    }

    fun isRpcRunning(): Boolean {
        return running
    }

    /**
     * Activity Name of Rpc
     *
     * @param activity_name
     * @return
     */
    fun setName(activity_name: String?): KizzyRPC {
        this.activityName = activity_name
        return this
    }

    /**
     * Details of Rpc
     *
     * @param details
     * @return
     */
    fun setDetails(details: String?): KizzyRPC {
        this.details = details
        return this
    }

    /**
     * Rpc State
     *
     * @param state
     * @return
     */
    fun setState(state: String?): KizzyRPC {
        this.state = state
        return this
    }

    /**
     * Party of Rpc
     *
     * @param current Current party size
     * @param max Max party size
     * @return
     */
    fun setPartySize(current: Int?, max: Int?): KizzyRPC {
        if (current != null && max != null) {
            this.partyCurrent = current
            this.partyMax = max
        }
        return this
    }

    /**
     * Large image on rpc
     * How to get Image ?
     * Upload image to any discord chat and copy its media link it should look like "https://media.discordapp.net/attachments/90202992002/xyz.png" now just use the image link from attachments part
     * so it would look like: .setLargeImage("attachments/90202992002/xyz.png")
     * @param large_image
     * @return
     */
    fun setLargeImage(large_image: RpcImage?, large_text: String? = null): KizzyRPC {
        this.largeText = large_text.takeIf { !it.isNullOrEmpty() }
        this.largeImage = large_image
        return this
    }

    /**
     * Small image on Rpc
     *
     * @param small_image
     * @return
     */
    fun setSmallImage(small_image: RpcImage?, small_text: String? = null): KizzyRPC {
        this.smallText = small_text.takeIf { !it.isNullOrEmpty() }
        this.smallImage = small_image
        return this
    }

    /**
     * start timestamps
     *
     * @param start_timestamps
     * @return
     */
    fun setStartTimestamps(start_timestamps: Long?): KizzyRPC {
        this.startTimestamps = start_timestamps
        return this
    }

    /**
     * stop timestamps
     *
     * @param stop_timestamps
     * @return
     */
    fun setStopTimestamps(stop_timestamps: Long?): KizzyRPC {
        this.stopTimestamps = stop_timestamps
        return this
    }

    /**
     * Activity Types
     * 0: Playing
     * 1: Streaming
     * 2: Listening
     * 3: Watching
     * 5: Competing
     *
     * @param type
     * @return
     */
    fun setType(type: Int): KizzyRPC {
        if (type in 0..5)
            this.type = type
        else this.type = 0
        return this
    }

    /** Status type for profile online,idle,dnd
     *
     * @param status
     * @return
     */
    fun setStatus(status: String?): KizzyRPC {
        this.status = status
        return this
    }

    /** Platform type for profile xbox,playstation,pc,ios,android etc.
     *
     * @param platform
     * @return
     */
    fun setPlatform(platform: String?): KizzyRPC {
        this.platform = platform
        return this
    }

    /**
     * Button1 text
     * @param button1_Text
     * @return
     */
    fun setButton1(button1_Text: String?): KizzyRPC {
        buttons[0] = button1_Text
        return this
    }

    /**
     * Button2 text
     * @param button2_text
     * @return
     */
    fun setButton2(button2_text: String?): KizzyRPC {
        buttons[1] = button2_text
        return this
    }

    /**
     * Button1 url
     * @param url
     * @return
     */
    fun setButton1URL(url: String?): KizzyRPC {
        buttonUrl[0] = url
        return this
    }

    /**
     * Button2 url
     * @param url
     * @return
     */
    fun setButton2URL(url: String?): KizzyRPC {
        buttonUrl[1] = url
        return this
    }

    /**
     * Streaming Url
     * The Social SDK has no streaming URL field. This is retained for caller
     * compatibility; the URL cannot be published as a streaming activity URL.
     */
    fun setStreamUrl(url: String?): KizzyRPC {
        this.url = url
        return this
    }

    private fun String.sanitize(): String {
        return take(128).takeIf { it.length >= 2 }.orEmpty()
    }

    private fun validButtonUrl(value: String?): String {
        val candidate = value?.trim().orEmpty()
        if (candidate.length !in 1..512 || candidate.any { it.isWhitespace() || it.isISOControl() }) return ""
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return ""
        return candidate.takeIf {
            (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
                !uri.host.isNullOrBlank() && uri.userInfo == null
        }.orEmpty()
    }

    private fun buttonPair(index: Int): Pair<String, String> {
        val label = buttons[index]?.trim()?.take(32).orEmpty()
        val link = validButtonUrl(buttonUrl[index])
        return if (label.isNotEmpty() && link.isNotEmpty()) label to link else "" to ""
    }

    private fun Long?.toSdkMilliseconds(): Long {
        return if (this != null && this > 0L) this else 0L
    }

    private suspend fun RpcImage?.resolveSdkImage(): String? {
        return this?.resolveImage(kizzyRepository)?.toSdkImageUrl()?.takeIf { it.length in 1..300 }
    }

    private fun presenceValues(
        name: String?,
        details: String?,
        state: String?,
        largeImageUrl: String?,
        largeText: String?,
        smallImageUrl: String?,
        smallText: String?,
        partyCurrent: Int?,
        partyMax: Int?,
        status: String?,
        platform: String?,
        type: Int,
    ): Array<String> {
        val first = buttonPair(0)
        val second = buttonPair(1)
        return arrayOf(
        name.orEmpty(),
        details.orEmpty(),
        state.orEmpty(),
        largeImageUrl.orEmpty(),
        largeText.orEmpty(),
        smallImageUrl.orEmpty(),
        smallText.orEmpty(),
        first.first,
        first.second,
        second.first,
        second.second,
        partyCurrent?.toString().orEmpty(),
        partyMax?.toString().orEmpty(),
        status.orEmpty(),
        platform.orEmpty(),
        applicationIdNumber.takeIf { it.isNotEmpty() } ?: Constants.APPLICATION_ID,
        type.toString(),
        )
    }

    private fun dispatchPresence(
        values: Array<String>,
        startMilliseconds: Long,
        endMilliseconds: Long,
    ) {
        if (!Prefs.hasDiscordSession()) {
            logger.e(
                tag = "KizzyRPC",
                event = "No Discord account is linked. Sign in with Discord first."
            )
            running = false
            return
        }
        running = true
        discordSocialManager.updatePresence(
            DiscordPresencePayload(
                values = values,
                startMilliseconds = startMilliseconds,
                endMilliseconds = endMilliseconds,
            )
        )
    }

    suspend fun build() {
        if (!Prefs.hasDiscordSession()) {
            running = false
            logger.e("KizzyRPC", "No Discord account is linked. Sign in with Discord first.")
            return
        }
        if (!url.isNullOrBlank()) {
            logger.w("KizzyRPC", "Discord Social SDK does not support streaming URLs.")
        }
        if (applicationIdNumber.isNotBlank() && applicationIdNumber != Constants.APPLICATION_ID) {
            logger.w("KizzyRPC", "Discord Social SDK uses the linked application's ID; custom application IDs are not supported.")
        }
        val largeImageUrl = largeImage.resolveSdkImage()
        val smallImageUrl = smallImage.resolveSdkImage()
        val start = startTimestamps.toSdkMilliseconds()
        val end = stopTimestamps.toSdkMilliseconds()
        val values = presenceValues(
            name = activityName,
            details = details?.sanitize(),
            state = state?.sanitize(),
            largeImageUrl = largeImageUrl,
            largeText = largeText?.sanitize(),
            smallImageUrl = smallImageUrl,
            smallText = smallText?.sanitize(),
            partyCurrent = partyCurrent,
            partyMax = partyMax,
            status = status?.sanitize(),
            platform = platform?.sanitize(),
            type = type,
        )
        dispatchPresence(values, start, end)
    }

    suspend fun updateRPC(commonRpc: CommonRpc, enableTimestamps: Boolean? = true) {
        if (!running || !Prefs.hasDiscordSession()) return
        if (commonRpc.partyCurrentSize != null && commonRpc.partyMaxSize != null) {
            partyCurrent = commonRpc.partyCurrentSize
            partyMax = commonRpc.partyMaxSize
        }
        val effectiveStart = commonRpc.time?.start
        val effectiveEnd = commonRpc.time?.end
        val start = if (enableTimestamps == true) effectiveStart.toSdkMilliseconds() else 0L
        val end = if (enableTimestamps == true) effectiveEnd.toSdkMilliseconds() else 0L
        val largeImageUrl = commonRpc.largeImage.resolveSdkImage()
        val smallImageUrl = commonRpc.smallImage.resolveSdkImage()
        val values = presenceValues(
            name = commonRpc.name,
            details = commonRpc.details?.takeIf { it.isNotEmpty() }?.sanitize(),
            state = commonRpc.state?.takeIf { it.isNotEmpty() }?.sanitize(),
            largeImageUrl = largeImageUrl,
            largeText = commonRpc.largeText?.sanitize(),
            smallImageUrl = smallImageUrl,
            smallText = commonRpc.smallText?.sanitize(),
            partyCurrent = partyCurrent,
            partyMax = partyMax,
            status = status?.sanitize(),
            platform = commonRpc.platform?.sanitize(),
            type = commonRpc.type ?: Prefs[CUSTOM_ACTIVITY_TYPE, 0],
        )
        dispatchPresence(values, start, end)
    }
}
