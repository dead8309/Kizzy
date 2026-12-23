package com.my.kizzy.data.discord

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.discord.socialsdk.DiscordSocialSdkInit
import com.my.kizzy.data.remote.Discord
import com.my.kizzy.domain.interfaces.Logger
import com.my.kizzy.domain.model.user.User
import com.my.kizzy.preference.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class DiscordSessionState(
    val signedIn: Boolean = false,
    val ready: Boolean = false,
    val linking: Boolean = false,
    val awaitingAuthorization: Boolean = false,
    val profile: User? = null,
    val error: String? = null,
)

data class DiscordPresencePayload(
    val values: Array<String>,
    val startMilliseconds: Long,
    val endMilliseconds: Long,
)

/**
 * Owns the downloaded Discord Social SDK library, OAuth account linking and the
 * account-scoped Rich Presence session. Public OAuth uses PKCE in the browser,
 * then exchanges the authorization code through the native SDK.
 */
@Singleton
class DiscordSocialManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: HttpClient,
    @Discord private val discordBaseUrl: String,
    private val json: Json,
    private val logger: Logger,
) {
    companion object {
        private const val TAG = "DiscordSocialManager"
        private const val APPLICATION_ID = 1585044637087957196L
        private const val CLIENT_ID = "1585044637087957196"
        private const val REDIRECT_SCHEME = "discord-1585044637087957196"
        // Discord requires this exact mobile redirect URI for the custom scheme.
        private const val REDIRECT_URI = "$REDIRECT_SCHEME:/authorize/callback"
        private const val CALLBACK_PATH = "/authorize/callback"
        private const val AUTHORIZE_URL = "https://discord.com/oauth2/authorize"
        private const val FALLBACK_PRESENCE_SCOPES = "openid sdk.social_layer_presence"
        private const val REFRESH_SKEW_MS = 60_000L
        private const val PRESENCE_TIMEOUT_MS = 15_000L
        private const val LIBRARY_RELATIVE_PATH = "discord-sdk/libdiscord_partner_sdk.so"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val secureRandom = SecureRandom()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchingProfile = AtomicBoolean(false)
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(DiscordSessionState())
    val state: kotlinx.coroutines.flow.StateFlow<DiscordSessionState> = _state

    private var initialized = false
    private var started = false
    private var linkedReady = false
    private var linking = false
    private var authError: String? = null
    private var lastPresence: DiscordPresencePayload? = null
    private var presenceGeneration = 0L
    private var pendingRequestId = 0L
    private var pendingTimeout: Runnable? = null
    private var pendingCallbackUri: Uri? = null
    @Volatile
    private var attachedActivity: Activity? = null
    @Volatile
    var lastInitializationError: String? = null
        private set

    init {
        resetSessionIfClientChanged()
        _state.value = DiscordSessionState(
            signedIn = Prefs.hasDiscordSession(),
            profile = Prefs.getUser(),
        )
    }

    private val libraryFile: File
        get() = File(context.filesDir, LIBRARY_RELATIVE_PATH)

    private val pump = object : Runnable {
        override fun run() {
            if (!started) return
            try {
                var result = DiscordSocialSdk.nativePoll()
                while (result != null) {
                    handleNativeEvent(result)
                    result = DiscordSocialSdk.nativePoll()
                }
                if (started) mainHandler.postDelayed(this, 50L)
            } catch (error: Throwable) {
                logger.e(TAG, "SDK callback pump failed: ${error.message}")
                handleNativeFailure(error)
            }
        }
    }

    fun attachActivity(activity: Activity) {
        attachedActivity = activity
        if (!initialized) return
        runOnMain {
            try {
                if (!activity.isDestroyed) {
                    DiscordSocialSdkInit.setEngineActivity(activity)
                }
            } catch (error: Throwable) {
                logger.e(TAG, "Could not attach SDK activity: ${error.message}")
            }
        }
    }

    fun detachActivity(activity: Activity) {
        if (attachedActivity === activity) {
            attachedActivity = null
        }
        runOnMain {
            try {
                DiscordSocialSdkInit.releaseEngineActivity(activity)
            } catch (error: Throwable) {
                logger.e(TAG, "Could not detach SDK activity: ${error.message}")
            }
        }
    }

    /**
     * Loads the downloaded native SDK and bridge, attaches the engine activity when
     * one is available, and resumes a stored account session when present.
     * Must be called on the main thread.
     */
    fun initialize(activity: Activity? = null): Boolean {
        if (activity != null) attachedActivity = activity
        if (!initialized) {
            val library = libraryFile
            if (!library.isFile || library.length() == 0L) {
                lastInitializationError = "The Discord SDK is not installed."
                return false
            }
            try {
                System.load(library.absolutePath)
                System.loadLibrary("kizzy_discord")
                DiscordSocialSdkInit.initialize(context)
                initialized = true
            } catch (error: Throwable) {
                initialized = false
                lastInitializationError = error.message ?: "Could not load the Discord SDK."
                logger.e(TAG, "SDK load failed: ${error.message}")
                return false
            }
        }
        if (!initialized) {
            lastInitializationError = "The Discord SDK is not installed."
            return false
        }
        return try {
            DiscordSocialSdkInit.initialize(context)
            val targetActivity = activity ?: attachedActivity
            if (targetActivity != null && !targetActivity.isDestroyed) {
                DiscordSocialSdkInit.setEngineActivity(targetActivity)
            }
            if (!started) startNative()
            val deferredCallback = pendingCallbackUri
            pendingCallbackUri = null
            if (deferredCallback != null) {
                handleOAuthCallback(deferredCallback)
            } else {
                resumeLinkedAccountIfNeeded()
            }
            lastInitializationError = null
            true
        } catch (error: Throwable) {
            lastInitializationError = error.message ?: "Could not initialize the Discord SDK."
            logger.e(TAG, "SDK initialization failed: ${error.message}")
            false
        }
    }

    /** Initializes the SDK from a service or the application context when needed. */
    fun initializeIfPossible(): Boolean {
        if (initialized) return true
        return initialize(attachedActivity)
    }

    /** Cancels an in-progress browser authorization that has not returned yet. */
    fun cancelAuthorization() {
        if (linking) return
        clearPendingOAuth()
        updateState {
            it.copy(awaitingAuthorization = false, error = null)
        }
    }

    fun isOAuthCallback(uri: Uri?): Boolean {
        if (uri == null) return false
        if (!REDIRECT_SCHEME.equals(uri.scheme, ignoreCase = true)) return false
        val path = uri.path?.trimEnd('/') ?: return false
        return path == CALLBACK_PATH
    }

    fun beginOAuth(context: Context) {
        if (!initialized && !initializeIfPossible()) {
            updateState {
                it.copy(
                    awaitingAuthorization = false,
                    linking = false,
                    error = "Discord SDK is not ready. Restart Kizzy and try again.",
                )
            }
            return
        }
        if (!started) startNative()
        val verifier = randomUrlSafe(32)
        val stateToken = randomUrlSafe(32)
        val scopesFromSdk = runCatching {
            DiscordSocialSdk.nativePresenceScopes()
        }.getOrNull().orEmpty().ifBlank { FALLBACK_PRESENCE_SCOPES }
        val scopes = buildList {
            add("identify")
            addAll(scopesFromSdk.split(Regex("\\s+")).filter { it.isNotBlank() })
        }.distinct().joinToString(" ")

        Prefs[Prefs.OAUTH_CODE_VERIFIER] = verifier
        Prefs[Prefs.OAUTH_STATE] = stateToken
        Prefs[Prefs.OAUTH_SCOPES] = scopes
        Prefs[Prefs.OAUTH_REDIRECT_URI] = REDIRECT_URI
        authError = null
        updateState {
            it.copy(awaitingAuthorization = true, linking = false, error = null)
        }

        val uri = Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("scope", scopes)
            .appendQueryParameter("state", stateToken)
            .appendQueryParameter("code_challenge", challenge(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("prompt", "consent")
            .build()

        try {
            val intent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .intent
                .apply {
                    data = uri
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openInBrowserOrFail(context, uri)
        } catch (_: Exception) {
            openInBrowserOrFail(context, uri)
        }
    }

    private fun openInBrowserOrFail(context: Context, uri: Uri) {
        try {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: ActivityNotFoundException) {
            clearPendingOAuth()
            updateState {
                it.copy(
                    awaitingAuthorization = false,
                    linking = false,
                    error = "No browser is available to open Discord.",
                )
            }
        } catch (error: Exception) {
            clearPendingOAuth()
            updateState {
                it.copy(
                    awaitingAuthorization = false,
                    linking = false,
                    error = error.message ?: "Could not open Discord sign-in.",
                )
            }
        }
    }

    fun handleOAuthCallback(uri: Uri) {
        if (!isOAuthCallback(uri)) return
        if (!initialized) {
            pendingCallbackUri = uri
            return
        }
        val returnedState = uri.getQueryParameter("state")
        val expectedState = Prefs[Prefs.OAUTH_STATE, ""]
        if (expectedState.isBlank() || returnedState.isNullOrBlank() || returnedState != expectedState) {
            failAuth("Discord sign-in state did not match. Please try again.", awaiting = false)
            return
        }
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            val description = uri.getQueryParameter("error_description").orEmpty()
            clearPendingOAuth()
            failAuth(
                if (error.equals("access_denied", ignoreCase = true)) {
                    "Discord sign-in was canceled."
                } else if (description.isBlank()) {
                    "Discord sign-in failed ($error)."
                } else {
                    "Discord sign-in failed: $description"
                },
                awaiting = false,
            )
            return
        }

        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            clearPendingOAuth()
            failAuth("Discord did not return an authorization code.", awaiting = false)
            return
        }

        val verifier = Prefs[Prefs.OAUTH_CODE_VERIFIER, ""]
        val redirect = Prefs[Prefs.OAUTH_REDIRECT_URI, ""].ifBlank { REDIRECT_URI }
        clearPendingOAuth()

        if (verifier.isBlank()) {
            failAuth("Discord sign-in session expired. Please try again.", awaiting = false)
            return
        }
        if (!initialized) {
            failAuth("Discord SDK is not ready. Restart Kizzy and try again.", awaiting = false)
            return
        }

        authError = null
        linking = true
        updateState {
            it.copy(
                awaitingAuthorization = false,
                linking = true,
                error = null,
            )
        }
        runOnMain {
            try {
                if (!started) startNative()
                DiscordSocialSdk.nativeExchangeToken(code, verifier, redirect)
            } catch (failure: Throwable) {
                handleNativeFailure(failure)
            }
        }
    }

    fun ensureProfile(force: Boolean = false) {
        if (!Prefs.hasDiscordSession()) return
        if (!force && _state.value.profile != null) return
        fetchProfile()
    }

    fun retrySession() {
        runOnMain {
            if (!Prefs.hasDiscordSession()) return@runOnMain
            if (!initialized && !initializeIfPossible()) {
                failAuth("Discord SDK is not ready. Restart Kizzy and try again.", awaiting = false)
                return@runOnMain
            }
            if (linkedReady) {
                fetchProfile()
            } else {
                resumeLinkedAccountIfNeeded()
            }
        }
    }

    fun updatePresence(payload: DiscordPresencePayload) {
        runOnMain {
            lastPresence = payload
            if (!initialized && !initializeIfPossible()) {
                logger.w(TAG, "Discord SDK is not initialized; presence was not sent.")
                return@runOnMain
            }
            if (!started) {
                try {
                    startNative()
                } catch (error: Throwable) {
                    logger.w(TAG, "Discord SDK is not started; presence was not sent.")
                    return@runOnMain
                }
            }
            if (!Prefs.hasDiscordSession()) {
                logger.w(TAG, "No linked Discord account; presence was not sent.")
                return@runOnMain
            }
            if (!linkedReady) {
                // Retry transient connection failures. Sessions rejected by
                // Discord are cleared as fatal auth errors, so a stored session
                // here is still worth reconnecting.
                if (!linking && Prefs.hasDiscordSession()) resumeLinkedAccountIfNeeded()
                return@runOnMain
            }
            sendPresence(payload)
        }
    }

    fun clearPresence() {
        runOnMain {
            lastPresence = null
            presenceGeneration++
            pendingRequestId = 0L
            cancelPendingTimeout()
            if (started) {
                runCatching { DiscordSocialSdk.nativeClear() }
            }
        }
    }

    fun logout() {
        runOnMain {
            lastPresence = null
            presenceGeneration++
            pendingRequestId = 0L
            cancelPendingTimeout()
            mainHandler.removeCallbacks(pump)
            if (started) {
                runCatching { DiscordSocialSdk.nativeStop() }
            }
            started = false
            linkedReady = false
            linking = false
            authError = null
            pendingCallbackUri = null
            Prefs.clearAccountSession()
            _state.value = DiscordSessionState(signedIn = false)
            logger.i(TAG, "Discord account session cleared")
        }
    }

    private fun startNative() {
        if (started) return
        DiscordSocialSdk.nativeStart(APPLICATION_ID)
        started = true
        mainHandler.removeCallbacks(pump)
        mainHandler.post(pump)
    }

    private fun resumeLinkedAccountIfNeeded() {
        if (linking || linkedReady) return
        if (!Prefs.hasDiscordSession()) return
        val access = Prefs[Prefs.SDK_ACCESS_TOKEN, ""]
        val refresh = Prefs[Prefs.SDK_REFRESH_TOKEN, ""]
        if (access.isBlank() || refresh.isBlank()) {
            Prefs.clearAccountSession()
            _state.value = DiscordSessionState(signedIn = false)
            failAuth("Link your Discord account to use Rich Presence.", awaiting = false)
            return
        }
        if (!started) startNative()
        linking = true
        authError = null
        updateState {
            it.copy(
                signedIn = true,
                linking = true,
                awaitingAuthorization = false,
                error = null,
            )
        }
        val expiresAt = Prefs[Prefs.SDK_TOKEN_EXPIRES_AT, 0L]
        val shouldRefresh = expiresAt > 0L &&
                System.currentTimeMillis() >= expiresAt - REFRESH_SKEW_MS
        try {
            DiscordSocialSdk.nativeResumeLink(access, refresh, shouldRefresh)
        } catch (failure: Throwable) {
            handleNativeFailure(failure)
        }
    }

    private fun handleNativeEvent(event: String) {
        when {
            event == "AUTH_TOKENS" -> {
                val tokens = DiscordSocialSdk.nativeTakeAccountTokens()
                val expiresIn = tokens?.getOrNull(2)?.toLongOrNull() ?: 0L
                if (tokens == null || tokens.size < 3 ||
                    tokens[0].isBlank() || tokens[1].isBlank() || expiresIn <= 0L
                ) {
                    failAuth("Discord did not return a usable account session.", awaiting = false)
                    return
                }
                Prefs[Prefs.SDK_ACCESS_TOKEN] = tokens[0]
                Prefs[Prefs.SDK_REFRESH_TOKEN] = tokens[1]
                Prefs[Prefs.SDK_TOKEN_EXPIRES_AT] =
                    System.currentTimeMillis() + expiresIn * 1000L
                updateState {
                    it.copy(
                        signedIn = true,
                        awaitingAuthorization = false,
                        error = null,
                    )
                }
            }

            event == "AUTH_READY" -> {
                linkedReady = true
                linking = false
                authError = null
                updateState {
                    it.copy(
                        signedIn = true,
                        ready = true,
                        linking = false,
                        awaitingAuthorization = false,
                        error = null,
                    )
                }
                logger.i(TAG, "Discord account linked and ready")
                lastPresence?.let { sendPresence(it) }
                fetchProfile()
            }

            event == "AUTH_RECONNECTING" -> {
                linkedReady = false
                updateState { it.copy(ready = false) }
            }

            event.startsWith("AUTH_USER:") -> {
                val parts = event.removePrefix("AUTH_USER:").split(":", limit = 2)
                parts.getOrNull(0)?.takeIf { it.isNotBlank() }?.let {
                    Prefs[Prefs.USER_ID] = it
                }
                logger.d(TAG, "Discord account user event received")
            }

            event.startsWith("AUTH_AVATAR:") -> {
                val url = event.removePrefix("AUTH_AVATAR:")
                val parsed = runCatching { Uri.parse(url) }.getOrNull()
                if (parsed?.scheme == "https" && parsed.host == "cdn.discordapp.com") {
                    Prefs[Prefs.SDK_LINKED_AVATAR_URL] = url
                }
            }

            event.startsWith("AUTH_ERROR:") -> {
                linkedReady = false
                linking = false
                val message = event.removePrefix("AUTH_ERROR:").ifBlank {
                    "Discord account linking failed."
                }
                failAuth(message, awaiting = false)
            }

            event.startsWith("AUTH_FATAL:") -> {
                linkedReady = false
                linking = false
                val message = event.removePrefix("AUTH_FATAL:").ifBlank {
                    "Your Discord session expired. Sign in with Discord again."
                }
                failAuth(message, awaiting = false, clearSession = true)
            }

            else -> {
                val id = event.substringBefore(':', "").toLongOrNull()
                if (id != null && id == pendingRequestId) {
                    pendingRequestId = 0L
                    cancelPendingTimeout()
                    val message = event.substringAfter(':', "")
                    if (message == "OK") {
                        logger.d(TAG, "Discord presence update accepted")
                    } else {
                        logger.e(TAG, "Discord presence update failed: $message")
                    }
                } else {
                    logger.d(TAG, "Ignoring SDK event: $event")
                }
            }
        }
    }

    private fun handleNativeFailure(error: Throwable) {
        mainHandler.removeCallbacks(pump)
        runCatching { DiscordSocialSdk.nativeStop() }
        started = false
        linkedReady = false
        linking = false
        logger.e(TAG, "Discord SDK failed: ${error.message}")
        failAuth("Discord SDK stopped unexpectedly. Try again.", awaiting = false)
    }

    private fun sendPresence(payload: DiscordPresencePayload) {
        val request = ++presenceGeneration
        pendingRequestId = request
        cancelPendingTimeout()
        val timeout = Runnable {
            if (pendingRequestId == request) {
                pendingRequestId = 0L
                pendingTimeout = null
                logger.e(
                    TAG,
                    "Discord did not accept the presence update. Make sure Discord is installed and signed in.",
                )
            }
        }
        pendingTimeout = timeout
        mainHandler.postDelayed(timeout, PRESENCE_TIMEOUT_MS)
        try {
            DiscordSocialSdk.nativeUpdate(
                payload.values,
                payload.startMilliseconds,
                payload.endMilliseconds,
                request,
            )
        } catch (error: Throwable) {
            cancelPendingTimeout()
            pendingRequestId = 0L
            logger.e(TAG, "Presence update failed: ${error.message}")
        }
    }

    private fun cancelPendingTimeout() {
        pendingTimeout?.let { mainHandler.removeCallbacks(it) }
        pendingTimeout = null
    }

    private fun fetchProfile() {
        val token = Prefs[Prefs.SDK_ACCESS_TOKEN, ""]
        if (token.isBlank()) return
        if (!fetchingProfile.compareAndSet(false, true)) return
        scope.launch(Dispatchers.Main) {
            try {
                val response = httpClient.get("$discordBaseUrl/users/@me") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header(HttpHeaders.Accept, "application/json")
                }
                val body = response.bodyAsText()
                // Discard a response from a session that was logged out or refreshed
                // while the request was in flight.
                if (token != Prefs[Prefs.SDK_ACCESS_TOKEN, ""]) return@launch
                if (response.status.value !in 200..299) {
                    val message = "Could not load your Discord profile (HTTP ${response.status.value})."
                    logger.e(TAG, "$message $body")
                    if (_state.value.profile == null) {
                        updateState { it.copy(error = message) }
                    }
                    return@launch
                }
                val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (root == null) {
                    logger.e(TAG, "Invalid Discord profile response")
                    if (_state.value.profile == null) {
                        updateState { it.copy(error = "Discord returned an invalid profile.") }
                    }
                    return@launch
                }
                val user = parseDiscordUser(root)
                if (user.id.isNullOrBlank() || user.username.isNullOrBlank()) {
                    if (_state.value.profile == null) {
                        updateState { it.copy(error = "Discord returned an incomplete profile.") }
                    }
                    return@launch
                }
                Prefs[Prefs.USER_DATA] = json.encodeToString(user)
                Prefs[Prefs.USER_ID] = user.id.orEmpty()
                Prefs[Prefs.USER_BIO] = user.bio.orEmpty()
                Prefs[Prefs.USER_NITRO] = user.nitro ?: false
                updateState {
                    it.copy(
                        signedIn = true,
                        profile = user,
                        error = null,
                    )
                }
                logger.i(TAG, "Loaded Discord profile for ${user.username}")
            } catch (error: Throwable) {
                if (token != Prefs[Prefs.SDK_ACCESS_TOKEN, ""]) return@launch
                logger.e(TAG, "Discord profile request failed: ${error.message}")
                if (_state.value.profile == null) {
                    updateState {
                        it.copy(error = "Could not reach Discord. Check your connection and try again.")
                    }
                }
            } finally {
                fetchingProfile.set(false)
            }
        }
    }

    private fun parseDiscordUser(root: JsonObject): User {
        val id = root.stringOrNull("id")
        val avatar = root.stringOrNull("avatar")?.takeIf { it != "null" && it.isNotBlank() }
        val banner = root.stringOrNull("banner")?.takeIf { it != "null" && it.isNotBlank() }
        val discriminator = root.stringOrNull("discriminator")
        val premiumType = root.intOrNull("premium_type") ?: 0
        val decoration = (root["avatar_decoration_data"] as? JsonObject)
            ?.stringOrNull("asset")
            ?.takeIf { it != "null" && it.isNotBlank() }
        val badges = parseBadges(root["badges"] as? JsonArray)
        return User(
            bio = root.stringOrNull("bio").orEmpty(),
            nitro = premiumType in 1..3,
            accentColor = root.intOrNull("accent_color"),
            avatar = avatar,
            avatarDecoration = decoration,
            badges = badges,
            banner = banner,
            bannerColor = root.stringOrNull("banner_color")?.takeIf { it != "null" },
            discriminator = discriminator,
            id = id,
            publicFlags = root.intOrNull("public_flags") ?: root.intOrNull("flags"),
            username = root.stringOrNull("username"),
            special = null,
            verified = (root["verified"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false,
            globalName = root.stringOrNull("global_name")?.takeIf { it != "null" },
        )
    }

    private fun parseBadges(array: JsonArray?): List<com.my.kizzy.domain.model.user.Badge>? {
        if (array == null) return null
        val badges = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.stringOrNull("description") ?: obj.stringOrNull("name") ?: return@mapNotNull null
            val icon = obj.stringOrNull("icon") ?: return@mapNotNull null
            runCatching {
                com.my.kizzy.domain.model.user.Badge(
                    name = name,
                    icon = "https://cdn.discordapp.com/badge-icons/$icon.png",
                )
            }.getOrNull()
        }
        return badges.takeIf { it.isNotEmpty() }
    }

    private fun failAuth(
        message: String,
        awaiting: Boolean,
        clearSession: Boolean = false,
    ) {
        authError = message
        linkedReady = false
        linking = false
        if (clearSession) {
            lastPresence = null
            presenceGeneration++
            pendingRequestId = 0L
            cancelPendingTimeout()
            Prefs.clearAccountSession()
            mainHandler.removeCallbacks(pump)
            if (started) {
                runCatching { DiscordSocialSdk.nativeStop() }
            }
            started = false
            _state.value = DiscordSessionState(
                signedIn = false,
                ready = false,
                linking = false,
                awaitingAuthorization = awaiting,
                profile = null,
                error = message,
            )
            return
        }
        updateState {
            it.copy(
                signedIn = Prefs.hasDiscordSession(),
                ready = false,
                linking = false,
                awaitingAuthorization = awaiting,
                error = message,
            )
        }
    }

    private fun resetSessionIfClientChanged() {
        val storedClient = Prefs[Prefs.SDK_CLIENT_ID, ""]
        if (storedClient != CLIENT_ID) {
            if (storedClient.isNotEmpty() && Prefs.hasDiscordSession()) {
                Prefs.clearAccountSession()
            } else {
                Prefs.remove(Prefs.TOKEN)
            }
            Prefs[Prefs.SDK_CLIENT_ID] = CLIENT_ID
        }
    }

    private fun clearPendingOAuth() {
        Prefs.remove(Prefs.OAUTH_CODE_VERIFIER)
        Prefs.remove(Prefs.OAUTH_STATE)
        Prefs.remove(Prefs.OAUTH_SCOPES)
        Prefs.remove(Prefs.OAUTH_REDIRECT_URI)
    }

    private fun updateState(transform: (DiscordSessionState) -> DiscordSessionState) {
        _state.value = transform(_state.value)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(
            bytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
    }

    private fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(
            digest,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.intOrNull(key: String): Int? {
        val value = this[key] as? JsonPrimitive ?: return null
        return value.intOrNull ?: value.contentOrNull?.toIntOrNull()
    }
}
