package com.my.kizzy

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.google.android.material.color.DynamicColors
import com.my.kizzy.data.discord.DiscordSocialManager
import com.my.kizzy.feature_crash_handler.CrashHandlerConfig
import com.my.kizzy.feature_logs.LoggerProvider
import com.my.kizzy.feature_rpc_base.AppUtils
import com.my.kizzy.preference.PreferenceConfig
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import javax.inject.Provider

@HiltAndroidApp
class App: Application() {

    // Resolve lazily: the singleton reads MMKV preferences, which are initialized below.
    @Inject
    lateinit var discordSocialManager: Provider<DiscordSocialManager>

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        CrashHandlerConfig.apply()
        PreferenceConfig.apply(this)
        LoggerProvider.init()
        AppUtils.init(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                discordSocialManager.get().attachActivity(activity)
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                discordSocialManager.get().detachActivity(activity)
            }
        })
    }
}
