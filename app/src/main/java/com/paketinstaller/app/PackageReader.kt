package com.paketinstaller.app

import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.provider.DocumentsContract
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import javax.crypto.BadPaddingException
import javax.crypto.IllegalBlockSizeException
import org.json.JSONObject
import java.util.zip.ZipException
import java.util.zip.ZipFile

class PackageReader(private val context: Context) {
    private val resolver = context.contentResolver
    private val cacheRoot = File(context.cacheDir, "payloads")

    suspend fun prepare(files: List<PackageFile>, passwords: Map<Uri, String>): PreparedPackage = withContext(Dispatchers.IO) {
        if (files.isEmpty() || files.size > MAX_PARTS) {
            throw PackageInputException(R.string.file_limit, MAX_PARTS)
        }
        if (!cacheRoot.exists() && !cacheRoot.mkdirs()) throw PackageInputException(R.string.cache_error)
        val workingDir = java.nio.file.Files.createTempDirectory(cacheRoot.toPath(), "package-").toFile()
        try {
            var sourceBytes = 0L
            val sources = files.mapIndexed { index, file ->
                if (file.size != null && file.size > MAX_SOURCE_BYTES) {
                    throw PackageInputException(R.string.large_file)
                }
                val staged = File(workingDir, "source-$index")
                val limit = minOf(MAX_SOURCE_BYTES, MAX_TOTAL_BYTES - sourceBytes)
                if (limit <= 0 || (file.size != null && file.size > limit)) {
                    throw PackageInputException(R.string.large_file_set)
                }
                open(file.uri).use { input ->
                    staged.outputStream().use { sourceBytes += copy(input, it, limit) }
                }
                file to staged
            }
            val device = deviceProfile()
            val parts = ArrayList<ApkPart>()
            val obb = ArrayList<ObbEntry>()
            var totalPartBytes = 0L
            var targeted = false
            for ((file, original) in sources) {
                val (staged, checksums) = readContainer(file, original, passwords[file.uri], workingDir)
                ZipFile(staged).use { zip ->
                    if (zip.getEntry(APK_MANIFEST) != null) {
                        val apk = File(workingDir, "part-${parts.size}.apk")
                        if (!staged.renameTo(apk)) throw PackageInputException(R.string.prepare_apk_error)
                        totalPartBytes += apk.length()
                        parts.add(ApkPart(apk, readManifest(zip)))
                    } else {
                        if (zip.getEntry("BundleConfig.pb") != null) {
                            throw AabConversionRequired()
                        }
                        if (zip.size() > MAX_ARCHIVE_ENTRIES) throw PackageInputException(R.string.too_many_entries)
                        val toc = zip.getEntry("toc.pb")
                        if (toc != null) targeted = true
                        val entryNames = if (toc != null) {
                            val tableBytes = zip.getInputStream(toc).use { readSmall(it, MAX_TOC) }
                            chooseBundleApks(tableBytes, Build.VERSION.SDK_INT, device,
                                context.packageManager.systemAvailableFeatures.mapNotNull { it.name })
                        } else {
                            zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".apk", true) }
                                .map { it.name }.toList()
                        }
                        if (entryNames.isEmpty()) {
                            val reason = when {
                                toc != null -> R.string.no_apks_variant
                                file.format == PackageFormat.APKM -> R.string.encrypted_apkm
                                else -> R.string.archive_no_apk
                            }
                            throw PackageInputException(reason)
                        }
                        if (entryNames.size + parts.size > MAX_PARTS || entryNames.toSet().size != entryNames.size) {
                            throw PackageInputException(R.string.apk_count_duplicate)
                        }
                        for (name in entryNames) {
                            val entry = zip.getEntry(name) ?: throw PackageInputException(R.string.entry_missing, name)
                            val limit = minOf(MAX_PART_BYTES, MAX_TOTAL_BYTES - totalPartBytes)
                            if (entry.size > limit || limit <= 0) throw PackageInputException(R.string.large_apk_set)
                            val target = File(workingDir, "part-${parts.size}.apk")
                            zip.getInputStream(entry).use { input ->
                                target.outputStream().use { output -> totalPartBytes += copy(input, output, limit) }
                            }
                            checksums[name]?.let { expected ->
                                if (!expected.equals(sha256(target), ignoreCase = true)) {
                                    throw PackageInputException(R.string.apkv_checksum)
                                }
                            }
                            parts.add(ApkPart(target, ZipFile(target).use { readManifest(it) }))
                        }
                        for (entry in zip.entries().asSequence().filter { !it.isDirectory }) {
                            val name = entry.name.substringAfterLast('/')
                            if (OBB_NAME.matches(name) && entry.size in 1..MAX_PART_BYTES && obb.size < MAX_OBB) {
                                obb.add(ObbEntry(staged, entry.name, name, entry.size))
                            }
                        }
                    }
                }
                if (parts.size > MAX_PARTS || totalPartBytes > MAX_TOTAL_BYTES) {
                    throw PackageInputException(R.string.large_apk_set)
                }
            }
            val base = parts.filter { it.manifest.split == null }.singleOrNull()
                ?: throw PackageInputException(if (parts.none { it.manifest.split == null }) {
                    R.string.base_missing
                } else {
                    R.string.multiple_bases
                })
            val meta = base.manifest
            if (parts.any { it.manifest.packageName != meta.packageName || it.manifest.versionCode != meta.versionCode }) {
                throw PackageInputException(R.string.apk_set_mismatch)
            }
            if (parts.map { it.manifest.split }.distinct().size != parts.size) {
                throw PackageInputException(R.string.duplicate_splits)
            }
            val selected = if (targeted) parts else chooseLegacySplits(parts, device)
            val includedNames = selected.mapNotNull { it.manifest.split }.toSet()
            if (selected.any { item ->
                    listOf(item.manifest.usesSplit, item.manifest.configForSplit)
                        .filterNotNull().any { it.isNotEmpty() && it !in includedNames }
                }) {
                throw PackageInputException(R.string.missing_splits)
            }
            val minSdk = selected.mapNotNull { it.manifest.minSdk }.maxOrNull()
            if (minSdk != null && minSdk > Build.VERSION.SDK_INT) {
                throw PackageInputException(R.string.min_sdk, minSdk)
            }
            val display = packageDisplay(base)
            val title = display.first?.takeIf { it.isNotBlank() && it != meta.packageName }
                ?: files.first().name.substringBeforeLast('.').takeUnless { it in listOf("base", "base-master", "Пакет") }
                ?: meta.packageName
            val dataFiles = obb.filter { OBB_NAME.matchEntire(it.name)?.groupValues?.get(1) == meta.packageName }
                .distinctBy { it.name }
            PreparedPackage(workingDir, if (files.size == 1) files.first().name else "${files.size} APK",
                if (files.size == 1) files.first().format else PackageFormat.APKS,
                title, meta.copy(versionName = display.second ?: meta.versionName, minSdk = minSdk),
                listOf(base) + selected.filter { it !== base }, dataFiles, display.third,
                if (targeted) null else LegacyVariants.create(parts, device))
        } catch (failure: Throwable) {
            workingDir.deleteRecursively()
            when (failure) {
                is ZipException -> throw PackageInputException(R.string.archive_open_error)
                else -> throw failure
            }
        }
    }

    private suspend fun readContainer(
        file: PackageFile,
        original: File,
        password: String?,
        workingDir: File,
    ): Pair<File, Map<String, String>> = ZipFile(original).use { zip ->
        val context = currentCoroutineContext()
        if (zip.getEntry(ApkvPayload.MARKER) == null) {
            val manifest = if (file.format == PackageFormat.APKV) zip.getEntry("manifest.json") else null
            val checksums = manifest?.let { entry ->
                zip.getInputStream(entry).use { readSmall(it, MAX_MANIFEST) }.let(::apkvChecksums)
            }.orEmpty()
            return@use original to checksums
        }
        if (password == null) throw ApkvPasswordRequired(file)
        val payload = zip.getEntry(ApkvPayload.PAYLOAD) ?: throw PackageInputException(R.string.apkv_no_payload)
        val manifest = zip.getEntry(ApkvPayload.MANIFEST) ?: throw PackageInputException(R.string.apkv_no_manifest)
        val output = File(workingDir, "${original.name}-apkv")
        try {
            val metadata = ByteArrayOutputStream()
            zip.getInputStream(manifest).use {
                ApkvPayload.decrypt(it, metadata, password, MAX_MANIFEST, context::ensureActive)
            }
            val checksums = try {
                apkvChecksums(metadata.toByteArray())
            } catch (_: org.json.JSONException) {
                throw ApkvPasswordRequired(file, rejected = true)
            }
            zip.getInputStream(payload).use { input ->
                output.outputStream().use { ApkvPayload.decrypt(input, it, password, MAX_SOURCE_BYTES, context::ensureActive) }
            }
            output to checksums
        } catch (_: BadPaddingException) {
            throw ApkvPasswordRequired(file, rejected = true)
        } catch (_: IllegalBlockSizeException) {
            throw PackageInputException(R.string.apkv_damaged)
        }
    }

    private fun apkvChecksums(bytes: ByteArray): Map<String, String> {
        val manifest = JSONObject(bytes.toString(Charsets.UTF_8))
        if (manifest.optString("format") != "apkv") throw PackageInputException(R.string.apkv_manifest_error)
        val checksums = manifest.optJSONObject("checksums") ?: return emptyMap()
        return checksums.keys().asSequence().associateWith { checksums.getString(it) }
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val context = currentCoroutineContext()
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    suspend fun cleanupOldCopies() = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1_000L
        cacheRoot.listFiles()?.filter { it.lastModified() in 1 until cutoff }?.forEach { it.deleteRecursively() }
    }

    suspend fun exportObb(packageInfo: PreparedPackage, tree: Uri) = withContext(Dispatchers.IO) {
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val target = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val existing = resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }.orEmpty()
        if (packageInfo.obb.any { it.name in existing }) {
            throw PackageInputException(R.string.obb_exists)
        }
        val created = ArrayList<Uri>()
        try {
            for (item in packageInfo.obb) {
                val document = DocumentsContract.createDocument(resolver, target, "application/octet-stream", item.name)
                    ?: throw PackageInputException(R.string.create_file_error)
                created.add(document)
                val output = resolver.openOutputStream(document, "w") ?: throw PackageInputException(R.string.folder_not_writable)
                output.use {
                    ZipFile(item.archive).use { zip ->
                        val entry = zip.getEntry(item.entry) ?: throw PackageInputException(R.string.obb_missing)
                        zip.getInputStream(entry).use { input ->
                            if (copy(input, output, item.bytes) != item.bytes) {
                                throw PackageInputException(R.string.obb_damaged)
                            }
                        }
                    }
                }
            }
        } catch (failure: Throwable) {
            created.forEach { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            throw failure
        }
    }

    private fun open(uri: Uri): InputStream {
        if (uri.scheme != "file" && uri.scheme != "content") throw PackageInputException(R.string.file_uri_error)
        return resolver.openInputStream(uri) ?: throw PackageInputException(R.string.open_file_error)
    }

    private fun deviceProfile(): DeviceProfile {
        val list = LocaleList.getDefault()
        return DeviceProfile(Build.SUPPORTED_ABIS.toList(), context.resources.displayMetrics.densityDpi,
            List(list.size()) { list[it] })
    }

    @Suppress("DEPRECATION")
    private fun packageDisplay(part: ApkPart): Triple<String?, String?, android.graphics.Bitmap?> {
        val manager = context.packageManager
        val info = runCatching { manager.getPackageArchiveInfo(part.file.absolutePath, 0) }.getOrNull()
            ?: return Triple(null, null, null)
        val label = info.applicationInfo?.let {
            it.sourceDir = part.file.absolutePath
            it.publicSourceDir = part.file.absolutePath
            runCatching { it.loadLabel(manager).toString() }.getOrNull()
        }
        return Triple(label, info.versionName, info.applicationInfo?.archiveIcon(manager))
    }

    private suspend fun readManifest(zip: ZipFile): ApkManifest {
        val entry = zip.getEntry(APK_MANIFEST) ?: throw PackageInputException(R.string.no_android_manifest)
        return try {
            BinaryManifest.read(zip.getInputStream(entry).use { readSmall(it, MAX_MANIFEST) })
        } catch (_: RuntimeException) {
            throw PackageInputException(R.string.apk_manifest_error)
        }
    }

    private suspend fun readSmall(input: InputStream, limit: Long): ByteArray {
        val buffer = ByteArrayOutputStream()
        copy(input, buffer, limit)
        return buffer.toByteArray()
    }

    private suspend fun copy(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw PackageInputException(R.string.file_size_limit)
            output.write(buffer, 0, read)
        }
        return total
    }

    companion object {
        private const val APK_MANIFEST = "AndroidManifest.xml"
        private const val MAX_SOURCE_BYTES = 4L * 1024 * 1024 * 1024
        private const val MAX_PART_BYTES = MAX_SOURCE_BYTES
        private const val MAX_TOTAL_BYTES = 8L * 1024 * 1024 * 1024
        private const val MAX_MANIFEST = 2L * 1024 * 1024
        private const val MAX_TOC = 16L * 1024 * 1024
        private const val MAX_PARTS = 256
        private const val MAX_ARCHIVE_ENTRIES = 20_000
        private const val MAX_OBB = 32
        private val OBB_NAME = Regex("(?:main|patch)\\.[0-9]+\\.([A-Za-z0-9_.]+)\\.obb")
    }
}
