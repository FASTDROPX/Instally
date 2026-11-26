package com.paketinstaller.app

import android.content.Context
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

internal class FileIcons(private val context: Context) {
    private data class Key(val uri: Uri, val modified: Long, val size: Long?)
    private data class Preview(val value: FileAppInfo?)
    private val cache = LruCache<Key, Preview>(128)
    private val reads = Semaphore(2)

    suspend fun load(file: PackageFile): FileAppInfo? = withContext(Dispatchers.IO) {
        if (file.format == PackageFormat.AAB || file.size?.let { it > MaxPreviewBytes } == true && file.uri.scheme != "file") {
            return@withContext null
        }
        val key = Key(file.uri, file.modified, file.size)
        cache.get(key)?.let { return@withContext it.value }
        reads.withPermit {
            cache.get(key)?.let { return@withPermit it.value }
            val preview = try {
                val local = if (file.uri.scheme == "file") file.uri.path?.let(::File) else null
                if (local != null) readFile(local, file.format) else {
                    val staged = File.createTempFile("icon-source-", ".apk", context.cacheDir)
                    try {
                        val input = context.contentResolver.openInputStream(file.uri)
                        if (input != null && input.use { copyPreview(it, staged) }) readFile(staged, file.format) else null
                    } finally {
                        staged.delete()
                    }
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                null
            }
            cache.put(key, Preview(preview))
            preview
        }
    }

    private suspend fun readFile(file: File, format: PackageFormat): FileAppInfo? {
        if (format == PackageFormat.APK) return readInfo(file)
        return ZipFile(file).use { archive ->
            if (archive.size() > 4096) return@use null
            val candidates = archive.entries().asSequence().filter {
                !it.isDirectory && it.name.endsWith(".apk", true) && it.size in 1..MaxPreviewBytes
            }.sortedByDescending {
                val name = it.name.substringAfterLast('/')
                when {
                    name == "base.apk" || name == "universal.apk" -> 3
                    name.startsWith("base-master") -> 2
                    name.startsWith("split_") || name.startsWith("config.") -> 0
                    else -> 1
                }
            }.take(2).toList()
            for (entry in candidates) {
                val staged = File.createTempFile("icon-apk-", ".apk", context.cacheDir)
                try {
                    if (archive.getInputStream(entry).use { copyPreview(it, staged) }) {
                        readInfo(staged)?.let { return@use it }
                    }
                } finally {
                    staged.delete()
                }
            }
            null
        }
    }

    private suspend fun copyPreview(input: InputStream, destination: File): Boolean {
        val scope = kotlinx.coroutines.currentCoroutineContext()
        destination.outputStream().use { output ->
            val buffer = ByteArray(128 * 1024)
            var total = 0L
            while (true) {
                scope.ensureActive()
                val count = input.read(buffer)
                if (count < 0) return true
                total += count
                if (total > MaxPreviewBytes) return false
                output.write(buffer, 0, count)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readInfo(file: File): FileAppInfo? {
        val manager = context.packageManager
        val info = manager.getPackageArchiveInfo(file.absolutePath, 0) ?: return null
        val application = info.applicationInfo ?: return null
        application.sourceDir = file.absolutePath
        application.publicSourceDir = file.absolutePath
        val installed = runCatching { manager.getPackageInfo(info.packageName, 0).longVersionCode }.getOrNull()
        return FileAppInfo(runCatching { application.loadLabel(manager).toString() }.getOrNull(), info.packageName,
            info.longVersionCode, info.versionName, installed, if (application.icon == 0) null else application.archiveIcon(manager))
    }

    private companion object {
        const val MaxPreviewBytes = 128L * 1024 * 1024
    }
}
