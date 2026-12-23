/*
 *
 *  ******************************************************************
 *  *  * Copyright (C) 2022
 *  *  * Ext.kt is part of Kizzy
 *  *  *  and can not be copied and/or distributed without the express
 *  *  * permission of yzziK(Vaibhav)
 *  *  *****************************************************************
 *
 *
 */

package com.my.kizzy.data.utils

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.DisplayMetrics
import android.webkit.MimeTypeMap
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import com.blankj.utilcode.util.AppUtils
import com.blankj.utilcode.util.FileIOUtils
import com.blankj.utilcode.util.FileUtils
import com.my.kizzy.data.remote.ApiResponse
import com.my.kizzy.data.remote.ImgurResponse
import com.my.kizzy.data.rpc.RpcImage
import com.my.kizzy.preference.Prefs
import io.ktor.client.call.body
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import java.io.File
import java.io.FileOutputStream

suspend fun HttpResponse.toImageURL(): String? {
    return try {
        if (this.status == HttpStatusCode.OK)
            this.body<ImgurResponse>().data.link
        else
            null
    } catch (e: Exception) {
        null
    }
}

suspend fun HttpResponse.toAttachmentAsset(): String? {
    return try {
        if (this.status == HttpStatusCode.OK)
            this.body<ApiResponse>().id
        else
            null
    } catch (e: Exception) {
        null
    }
}

/**
 * Converts Bitmap to file
 * @param context Context
 * @param outputPathFolder Folder name for storing the png file eg (images, media, custom)
 */
fun Bitmap?.toFile(context: Context, outputPathFolder: String): File {
    val dir = File(context.filesDir.toString() + File.separator + outputPathFolder)
    dir.mkdirs()
    val image = File(dir, "Temp.png")
    FileOutputStream(image).use {
        this?.compress(Bitmap.CompressFormat.PNG, 100, it)
    }
    return image
}

@Suppress("DEPRECATION")
fun Context.getAppInfo(packageName: String): ApplicationInfo {
    return this.packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
}

@Suppress("DEPRECATION")
fun ApplicationInfo.toBitmap(context: Context): Bitmap? {
    val res = context.packageManager.getResourcesForApplication(this)
    val icon = if (Prefs[Prefs.RPC_USE_LOW_RES_ICON, false])
        AppUtils.getAppIcon(this.packageName)
    else try {
        res.getDrawableForDensity(
            this.icon,
            DisplayMetrics.DENSITY_XXXHIGH
        )
    } catch (e: Resources.NotFoundException) {
        // Some apps ship icons without an XXXHIGH variant and certain OEM
        // resources throw instead of falling back (crash reported in #518),
        // so load the icon at the device's default density instead.
        res.getDrawable(this.icon)
    }

    val bitmap = icon?.let {
        Bitmap.createBitmap(
            it.intrinsicWidth,
            icon.intrinsicHeight,
            Bitmap.Config.ARGB_8888
        )
    }
    val canvas = bitmap?.let { Canvas(it) }
    if (icon != null) {
        if (canvas != null) {
            icon.setBounds(0, 0, canvas.width, canvas.height)
            icon.draw(canvas)
        }
    }
    return bitmap
}
fun String.toRpcImage(): RpcImage? {
    val value = trim()
    return if (value.isEmpty())
        null
    else if (value.startsWith("mp:"))
        RpcImage.DiscordImage(value.removePrefix("mp:"))
    else if (value.startsWith("attachments/") || value.startsWith("external/") || value.startsWith("app-assets/"))
        RpcImage.DiscordImage(value)
    else
        RpcImage.ExternalImage(value)
}

/**
 * Converts legacy Gateway/RPC media identifiers into URLs accepted by the
 * Discord Social SDK presence activity and by Coil previews.
 */
fun String.toSdkImageUrl(): String {
    val value = trim()
    if (value.isEmpty()) return ""
    val raw = value.removePrefix("mp:").trimStart('/')
    if (raw.startsWith("https://") || raw.startsWith("http://")) return raw
    val isMediaPath = value.startsWith("mp:") ||
            raw.startsWith("attachments/") ||
            raw.startsWith("external/") ||
            raw.startsWith("app-assets/")
    return if (isMediaPath) "https://media.discordapp.net/$raw" else value
}

fun Context.getFileName(uri: Uri): String = "temp_file.${getFileExtension(this, uri)}"

private fun getFileExtension(context: Context, uri: Uri): String? =
    if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
        MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri))
    } else {
        uri.path?.let { MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(File(it)).toString()) }
    }

fun Context.uriToFile(uri: Uri): File {
    val file = File(cacheDir,getFileName(uri))
    val inputStream = contentResolver.openInputStream(uri)
    inputStream?.use { input ->
        file.outputStream().use { out ->
            input.copyTo(out)
        }
    }
    return file
}

fun Context.shareAsFile(content: String?, fileName: String) {
    val tempFile = File("$filesDir/$fileName")
    if (FileUtils.isFileExists(tempFile)) {
        FileUtils.delete(tempFile)
    }
    FileIOUtils.writeFileFromString(tempFile, content)
    shareFile(tempFile)
}

fun Context.shareFile(file: File?) {
    if (file == null) return
    val uri = FileProvider.getUriForFile(this, "com.my.kizzy.provider", file)
    val intent = ShareCompat.IntentBuilder(this).setType("text/plain")
        .setStream(uri).intent.setAction(Intent.ACTION_SEND).setDataAndType(uri, "text/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    this.startActivity(Intent.createChooser(intent, "Share File With"))
}
