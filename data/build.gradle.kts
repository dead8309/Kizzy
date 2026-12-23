import com.android.build.api.dsl.LibraryDefaultConfig
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

plugins {
    id("kizzy.android.library")
    id("kizzy.android.hilt")
    alias(libs.plugins.kotlinx.serialization)
}

// Preserve Discord's SDK classes while replacing its eager native-library
// initializer with Kizzy's equivalent, which loads the verified runtime download.
val prepareDiscordSdk = tasks.register("prepareDiscordSdk") {
    val source = layout.projectDirectory.file("libs/discord_partner_sdk.aar")
    val output = layout.buildDirectory.file("generated/discord-sdk/discord_partner_sdk.aar")
    inputs.file(source)
    outputs.file(output)
    doLast {
        val target = output.get().asFile
        target.parentFile.mkdirs()
        ZipFile(source.asFile).use { aar ->
            ZipOutputStream(target.outputStream()).use { dest ->
                aar.entries().asSequence().forEach { entry ->
                    // SDK native libraries are downloaded after verification at runtime;
                    // keep only Prefab inputs/headers for the build-time bridge.
                    if (entry.name == "jni" || entry.name.startsWith("jni/")) {
                        return@forEach
                    }
                    dest.putNextEntry(ZipEntry(entry.name))
                    if (!entry.isDirectory) {
                        if (entry.name == "libs/discord_partner_sdk.jar") {
                            val jarBytes = ByteArrayOutputStream()
                            ZipInputStream(aar.getInputStream(entry)).use { input ->
                                ZipOutputStream(jarBytes).use { jar ->
                                    while (true) {
                                        val item = input.nextEntry ?: break
                                        if (item.name != "com/discord/socialsdk/DiscordSocialSdkInit.class") {
                                            jar.putNextEntry(ZipEntry(item.name))
                                            input.copyTo(jar)
                                            jar.closeEntry()
                                        }
                                        input.closeEntry()
                                    }
                                }
                            }
                            dest.write(jarBytes.toByteArray())
                        } else {
                            aar.getInputStream(entry).use { it.copyTo(dest) }
                        }
                    }
                    dest.closeEntry()
                }
            }
        }
    }
}

android {
    namespace = "com.my.kizzy.data"
    ndkVersion = "27.2.12479018"
    defaultConfig {
        buildConfigFieldFromGradleProperty("BASE_URL","BASE_URL")
        buildConfigFieldFromGradleProperty("DISCORD_API_BASE_URL","DISCORD_API_URL")
        buildConfigFieldFromGradleProperty("GITHUB_API_BASE_URL","GITHUB_API_URL")
        buildConfigFieldFromGradleProperty("IMGUR_API_BASE_URL", "IMGUR_API_URL")
    }

    buildFeatures {
        prefab = true
    }

    packaging {
        jniLibs.excludes += "**/libdiscord_partner_sdk.so"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation (libs.core.ktx)
    implementation (projects.domain)
    implementation (libs.bundles.network.ktor)
    implementation (libs.ktor.content.negotiation)
    implementation (libs.ktor.logging)
    implementation (libs.kotlinx.coroutine)
    implementation (libs.androidx.browser)
    implementation (projects.common.preference)
    implementation (projects.common.resources)
    implementation (libs.blankj.utilcodex)
    implementation(files(layout.buildDirectory.file("generated/discord-sdk/discord_partner_sdk.aar")).builtBy(prepareDiscordSdk))
    testImplementation(libs.junit)
}

fun LibraryDefaultConfig.buildConfigFieldFromGradleProperty(fieldName: String, gradlePropertyName: String) {
    val propertyValue = project.properties[gradlePropertyName] as? String
    if (propertyValue != null) {
        buildConfigField("String", fieldName, propertyValue)
    }
}
