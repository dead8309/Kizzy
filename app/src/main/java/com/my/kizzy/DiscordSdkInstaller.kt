package com.my.kizzy

import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object DiscordSdkInstaller {
    private const val VERSION = "1.11.25943"
    private const val RELEASE_URL =
        "https://github.com/KohaPaws/Nullstrap/releases/download/discord-sdk-$VERSION/"
    private const val MAX_FILE_SIZE = 12_000_000L
    private const val DIRECTORY_NAME = "discord-sdk"
    private const val LIBRARY_NAME = "libdiscord_partner_sdk.so"
    private const val TEMP_NAME = "download.tmp"

    private data class Asset(
        val abi: String,
        val sha256: String,
        val size: Long,
    )

    private val assets = mapOf(
        "arm64-v8a" to Asset(
            "arm64-v8a",
            "17e1b888e6f8857a77b02e80386fb5bfa2066a09800421e0516751b806a5284c",
            8_758_872L,
        ),
        "armeabi-v7a" to Asset(
            "armeabi-v7a",
            "1551bb20710a16f7c0d71be2a1207725deb341cb2535ed47240aaf03994c8275",
            5_605_080L,
        ),
        "x86" to Asset(
            "x86",
            "e85ac46347077da5279f73669f0f8fa7d065e8b51bc85a16cac42f2e13c7d085",
            9_935_396L,
        ),
        "x86_64" to Asset(
            "x86_64",
            "94da308033f13a88f50b6907a5fccc02e9ae7a167d14eabae6bd12e42614dab2",
            9_408_816L,
        ),
    )

    val architecture: String
        get() = deviceAbi() ?: "Unsupported"

    private fun deviceAbi(): String? {
        val processIs64Bit = Process.is64Bit()
        return Build.SUPPORTED_ABIS.firstOrNull { abi ->
            val asset = assets[abi] ?: return@firstOrNull false
            val is64Bit = asset.abi == "arm64-v8a" || asset.abi == "x86_64"
            is64Bit == processIs64Bit
        }
    }

    suspend fun install(filesDir: File) = withContext(Dispatchers.IO) {
        val abi = deviceAbi()
            ?: error("Discord SDK is not available for this device architecture")
        val asset = assets.getValue(abi)
        val directory = File(filesDir, DIRECTORY_NAME)
        val destination = File(directory, LIBRARY_NAME)
        if (destination.isFile &&
            destination.length() == asset.size &&
            destination.sha256() == asset.sha256
        ) {
            if (destination.canWrite()) {
                check(destination.setReadOnly()) { "Could not protect the Discord SDK." }
            }
            return@withContext
        }

        check(directory.isDirectory || directory.mkdirs()) {
            "Could not create the Discord SDK directory."
        }
        if (destination.exists()) {
            check(destination.delete()) { "Could not replace the Discord SDK." }
        }
        val temporary = File(directory, TEMP_NAME)
        check(!temporary.exists() || temporary.delete()) {
            "Could not clear an incomplete Discord SDK download."
        }
        try {
            val connection = (URL("${RELEASE_URL}discord-sdk-$VERSION-${asset.abi}.so")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            try {
                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "SDK download failed (HTTP ${connection.responseCode})"
                }
                check(connection.contentLengthLong <= MAX_FILE_SIZE) {
                    "Discord SDK file is too large."
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                connection.inputStream.use { input ->
                    temporary.outputStream().buffered().use { output ->
                        check(temporary.setReadOnly()) { "Could not protect the Discord SDK." }
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= MAX_FILE_SIZE) { "Discord SDK file is too large." }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(total == asset.size) { "Downloaded Discord SDK size did not match" }
                val checksum = digest.digest().joinToString("") {
                    "%02x".format(it.toInt() and 255)
                }
                check(checksum == asset.sha256) { "Downloaded SDK checksum did not match" }
                if (temporary.canWrite()) {
                    check(temporary.setReadOnly()) { "Could not protect the Discord SDK." }
                }
                check(temporary.renameTo(destination)) { "Could not install Discord SDK" }
                check(!destination.canWrite()) { "Installed Discord SDK is writable" }
            } finally {
                connection.disconnect()
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
