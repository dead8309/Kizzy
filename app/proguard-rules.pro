# OkHttp Rules
-dontwarn okhttp3.internal.platform.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# Ktor and serialization models
-keepclassmembers class io.ktor.http.** { *; }
-keep class com.my.kizzy.domain.model.** { <fields>; }
-keep class com.my.kizzy.data.remote.** { <fields>; }

# Preserve the Discord bridge and SDK JNI methods.
-keep class com.my.kizzy.data.discord.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class com.my.kizzy.data.discord.** {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class com.discord.** {
    native <methods>;
}
-dontwarn org.slf4j.impl.StaticLoggerBinder
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn com.my.kizzy.resources.R$drawable

# Native code calls these classes and methods by name.
-keep class com.discord.socialsdk.DiscordSocialSdkInit { *; }
