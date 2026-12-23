package com.my.kizzy.feature_profile.ui.login

import android.content.Context
import androidx.lifecycle.ViewModel
import com.my.kizzy.data.discord.DiscordSocialManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val discordSocialManager: DiscordSocialManager,
) : ViewModel() {
    val state: StateFlow<com.my.kizzy.data.discord.DiscordSessionState> =
        discordSocialManager.state

    fun beginOAuth(context: Context) {
        discordSocialManager.beginOAuth(context)
    }

    fun cancelAuthorization() {
        discordSocialManager.cancelAuthorization()
    }

    fun retrySession() = discordSocialManager.retrySession()
}
