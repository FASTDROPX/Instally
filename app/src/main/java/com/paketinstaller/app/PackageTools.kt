package com.paketinstaller.app

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class UpgradePreview(
    val currentVersion: String,
    val candidateVersion: String,
    val relation: VersionRelation,
    val signerMatch: Boolean?,
    val addedPermissions: List<String>,
)

enum class VersionRelation(val label: Int) {
    UPDATE(R.string.update), SAME(R.string.already_installed), OLDER(R.string.older_version);

    companion object {
        fun of(source: Long, installed: Long) = when {
            source > installed -> UPDATE
            source < installed -> OLDER
            else -> SAME
        }
    }
}

internal data class FileAppInfo(
    val label: String?,
    val packageName: String,
    val versionCode: Long,
    val versionName: String?,
    val installedVersion: Long?,
    val icon: android.graphics.Bitmap?,
)

internal data class BatchProgress(val total: Int, val installed: Int = 0, val failed: Int = 0, val skipped: Int = 0)

internal data class ExportPlan(val files: List<File>, val filename: String)

internal class PackageTools(private val context: Context) {
    private val manager = context.packageManager

    @Suppress("DEPRECATION")
    fun compare(item: PreparedPackage): UpgradePreview? {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS
        val installed = runCatching { manager.getPackageInfo(item.base.packageName, flags) }.getOrNull() ?: return null
        val base = item.parts.first().file
        val archive = runCatching { manager.getPackageArchiveInfo(base.path, flags) }.getOrNull()
        val requested = item.parts.mapNotNull { part ->
            (if (part.file == base) archive else runCatching {
                manager.getPackageArchiveInfo(part.file.path, PackageManager.GET_PERMISSIONS)
            }.getOrNull())?.requestedPermissions?.toList()
        }.flatten().toSet()
        val incomingSigners = archive?.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        val knownSigners = installed.signingInfo?.apkContentsSigners?.toSet().orEmpty()
        return UpgradePreview(
            installed.versionName ?: installed.longVersionCode.toString(),
            item.base.versionName ?: item.base.versionCode.toString(),
            VersionRelation.of(item.base.versionCode, installed.longVersionCode),
            if (incomingSigners.isEmpty() || knownSigners.isEmpty()) null else incomingSigners == knownSigners,
            (requested - installed.requestedPermissions.orEmpty().toSet()).sorted(),
        )
    }

    @Suppress("DEPRECATION")
    suspend fun exportPlan(packageName: String): ExportPlan = withContext(Dispatchers.IO) {
        val item = manager.getPackageInfo(packageName, 0)
        val app = item.applicationInfo ?: error("Приложение недоступно")
        val files = listOf(File(app.sourceDir)) + app.splitSourceDirs.orEmpty().map(::File)
        val extension = if (files.size == 1) "apk" else "apks"
        ExportPlan(files, "${item.packageName}-${item.longVersionCode}.$extension")
    }

    suspend fun export(plan: ExportPlan, uri: Uri) = withContext(Dispatchers.IO) {
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("Не удалось открыть файл")
        output.use {
            if (plan.files.size == 1) plan.files.single().inputStream().use { input -> copy(input, output) }
            else ZipOutputStream(output).use { zip ->
                plan.files.forEachIndexed { index, file ->
                    zip.putNextEntry(ZipEntry(if (index == 0) "base.apk" else "split-$index.apk"))
                    file.inputStream().use { input -> copy(input, zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    suspend fun removeSource(file: PackageFile): Boolean = withContext(Dispatchers.IO) {
        if (file.uri.scheme == "file") {
            val entry = File(requireNotNull(file.uri.path))
            // Refuse to remove a replacement that has appeared since indexing.
            entry.isFile && (file.size == null || entry.length() == file.size) &&
                (file.modified == 0L || entry.lastModified() == file.modified) && entry.delete()
        } else {
            DocumentsContract.isDocumentUri(context, file.uri) && DocumentsContract.deleteDocument(context.contentResolver, file.uri)
        }
    }

    private suspend fun copy(input: InputStream, output: OutputStream) {
        val scope = kotlinx.coroutines.currentCoroutineContext()
        val buffer = ByteArray(128 * 1024)
        while (true) {
            scope.ensureActive()
            val n = input.read(buffer)
            if (n < 0) return
            output.write(buffer, 0, n)
        }
    }
}
