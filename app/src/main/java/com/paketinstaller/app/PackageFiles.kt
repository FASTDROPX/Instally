package com.paketinstaller.app

import android.net.Uri
import java.io.File
import java.util.Locale

enum class PackageFormat(val label: String) {
    APK("APK"), XAPK("XAPK"), APKM("APKM"), APKS("APKS"), APKV("APKV"), APK_PLUS("APK+"), AAB("AAB"), ZIP("ZIP"), OTHER("Other");

    companion object {
        fun fromName(name: String): PackageFormat? = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "apk" -> APK
            "xapk" -> XAPK
            "apkm" -> APKM
            "apks" -> APKS
            "apkv" -> APKV
            "apk+", "apkplus" -> APK_PLUS
            "aab" -> AAB
            "zip" -> ZIP
            "sai", "apkb", "apkx", "apkp" -> OTHER
            else -> null
        }
    }
}

data class PackageFile(
    val uri: Uri,
    val name: String,
    val location: String,
    val size: Long?,
    val modified: Long,
) {
    val format get() = PackageFormat.fromName(name) ?: PackageFormat.OTHER
}

data class ApkManifest(
    val packageName: String,
    val split: String?,
    val versionCode: Long,
    val versionName: String?,
    val minSdk: Int?,
    val configForSplit: String?,
    val feature: Boolean,
    val usesSplit: String?,
)

data class ApkPart(val file: File, val manifest: ApkManifest)

data class ObbEntry(val archive: File, val entry: String, val name: String, val bytes: Long)

data class PreparedPackage(
    val root: File,
    val source: String,
    val format: PackageFormat,
    val title: String,
    val base: ApkManifest,
    val parts: List<ApkPart>,
    val obb: List<ObbEntry>,
    val icon: android.graphics.Bitmap? = null,
    val variants: LegacyVariants? = null,
) {
    val size = parts.sumOf { it.file.length() }
}

class PackageInputException(val messageId: Int, vararg val args: Any) : Exception()
