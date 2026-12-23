package com.my.kizzy.data.discord

/**
 * JNI surface implemented by data/src/main/cpp/discord_bridge.cpp.
 * Keep this class and its native method names intact for minified builds.
 */
internal object DiscordSocialSdk {
    external fun nativeStart(appId: Long)
    external fun nativeExchangeToken(code: String, verifier: String, redirect: String)
    external fun nativeResumeLink(access: String, refresh: String, shouldRefresh: Boolean)
    external fun nativeTakeAccountTokens(): Array<String>?
    external fun nativePresenceScopes(): String
    external fun nativeUpdate(values: Array<String>, start: Long, end: Long, requestId: Long)
    external fun nativeClear()
    external fun nativeStop()
    external fun nativePoll(): String?
}
