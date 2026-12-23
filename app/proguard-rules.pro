# Optional JVM TLS providers and logging backend referenced by dependencies.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.impl.StaticLoggerBinder

# Native code calls these classes and methods by name.
-keep class com.my.kizzy.data.discord.DiscordSocialSdk { *; }
-keep class com.discord.socialsdk.DiscordSocialSdkInit { *; }
