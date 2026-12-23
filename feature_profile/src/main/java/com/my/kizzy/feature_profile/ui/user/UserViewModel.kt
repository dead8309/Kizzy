/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * UserViewModel.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.feature_profile.ui.user

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.kizzy.data.discord.DiscordSessionState
import com.my.kizzy.data.discord.DiscordSocialManager
import com.my.kizzy.preference.Prefs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@HiltViewModel
class UserViewModel @Inject constructor(
    private val discordSocialManager: DiscordSocialManager,
) : ViewModel() {

    private val _state: MutableState<UserState> = mutableStateOf(UserState.Loading)
    val state: State<UserState> = _state

    init {
        discordSocialManager.state
            .onEach { session -> _state.value = session.toUserState() }
            .launchIn(viewModelScope)
        discordSocialManager.ensureProfile()
    }

    fun logout() {
        discordSocialManager.logout()
    }

    fun retrySession() = discordSocialManager.retrySession()

    private fun DiscordSessionState.toUserState(): UserState {
        val user = profile ?: Prefs.getUser()
        val errorMessage = error
        return when {
            errorMessage != null -> UserState.Error(errorMessage, user)
            user != null -> UserState.LoadingCompleted(user)
            else -> UserState.Loading
        }
    }
}
