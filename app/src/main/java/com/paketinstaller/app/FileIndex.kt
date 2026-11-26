package com.paketinstaller.app

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

data class IndexResult(val files: List<PackageFile>, val folderCount: Int, val incomplete: Boolean, val folders: Set<String>)

internal const val InternalStorageLabel = "Внутренняя память"

internal fun Context.canBrowseStorage(): Boolean = if (Build.VERSION.SDK_INT >= 30) {
    Environment.isExternalStorageManager()
} else {
    checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

class FileIndex(private val context: Context) {
    private val resolver = context.contentResolver

    suspend fun rebuild(onProgress: (Float) -> Unit): IndexResult = withContext(Dispatchers.IO) {
        val grants = resolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        val items = linkedMapOf<String, PackageFile>()
        val directories = linkedSetOf<String>()
        val storage = Environment.getExternalStorageDirectory()
        val volumes = if (context.canBrowseStorage()) {
            listOf(storage) + context.getExternalFilesDirs(null).mapNotNull { path ->
                path?.path?.substringBefore("/Android/data/")?.let(::File)?.takeIf { it != storage }
            }.distinct()
        } else emptyList()
        val roots = volumes.mapIndexed { index, root ->
            root to if (index == 0) InternalStorageLabel else "Накопитель ${root.name}"
        }
        var incomplete = false
        val localFolders = mutableListOf<Pair<File, String>>()
        roots.forEach { (root, label) ->
            directories += label
            val children = root.listFiles()
            if (children == null) {
                incomplete = true
            } else for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.isDirectory && !child.name.startsWith(".") && child.name != "Android") {
                    localFolders += child to "$label/${child.name}"
                } else if (child.isDirectory && child.name == "Android") {
                    val media = File(child, "media")
                    if (media.isDirectory && media.canRead()) localFolders += media to "$label/Android/media"
                } else if (child.isFile) addLocalFile(child, label, items)
            }
        }
        val total = localFolders.size + grants.size
        var processed = 0
        for ((folder, label) in localFolders) {
            if (!walkLocal(folder, label, items, directories)) incomplete = true
            onProgress((++processed).toFloat() / total)
        }
        for (grant in grants) {
            if (!walkTree(grant.uri, items, directories)) incomplete = true
            onProgress((++processed).toFloat() / total)
        }
        IndexResult(items.values.sortedWith(compareByDescending<PackageFile> { it.modified }.thenBy { it.name }),
            grants.size, incomplete, directories)
    }

    private suspend fun walkLocal(
        root: File,
        label: String,
        items: MutableMap<String, PackageFile>,
        directories: MutableSet<String>,
    ): Boolean {
        val pending = ArrayDeque<Pair<File, String>>()
        pending.add(root to label)
        var readable = true
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (folder, path) = pending.removeFirst()
            if (directories.size >= MAX_DIRECTORIES || items.size >= MAX_FILES) return false
            if (!directories.add(path)) continue
            val children = folder.listFiles()
            if (children == null) {
                readable = false
                continue
            }
            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.name.startsWith(".")) continue
                if (child.isDirectory && !java.nio.file.Files.isSymbolicLink(child.toPath())) {
                    pending.add(child to "$path/${child.name}")
                } else if (child.isFile) {
                    addLocalFile(child, path, items)
                    if (items.size >= MAX_FILES) return false
                }
            }
        }
        return readable
    }

    private fun addLocalFile(file: File, location: String, items: MutableMap<String, PackageFile>) {
        if (items.size >= MAX_FILES || PackageFormat.fromName(file.name) == null) return
        items.putIfAbsent(file.absolutePath, PackageFile(Uri.fromFile(file), file.name, location, file.length(), file.lastModified()))
    }

    suspend fun describe(uri: Uri): PackageFile = withContext(Dispatchers.IO) {
        val file = if (uri.scheme == "file") File(uri.path.orEmpty()) else null
        var name = file?.name
        var size = file?.takeIf { it.isFile }?.length()
        if (uri.scheme == "content") {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) {
                    if (!it.isNull(0)) name = it.getString(0)
                    if (!it.isNull(1)) size = it.getLong(1)
                }
            }
        }
        PackageFile(uri, name ?: "Пакет", file?.parent.orEmpty(), size?.takeIf { it >= 0 }, file?.lastModified() ?: 0L)
    }

    private suspend fun walkTree(tree: Uri, items: MutableMap<String, PackageFile>, directories: MutableSet<String>): Boolean {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val queue = ArrayDeque<Pair<String, String>>()
        val visited = HashSet<String>()
        queue.add(rootId to rootId.substringAfter(':').ifBlank { "Папка" })
        var readable = true
        val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (id, location) = queue.removeFirst()
            if (!visited.add(id)) continue
            directories += location
            if (directories.size > MAX_DIRECTORIES || visited.size > MAX_DIRECTORIES || items.size >= MAX_FILES) return false
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            try {
                val cursor = resolver.query(children, projection, null, null, null) ?: continue
                cursor.use {
                    while (it.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val child = it.getString(0) ?: continue
                        val name = it.getString(1) ?: continue
                        if (it.getString(2) == Document.MIME_TYPE_DIR) {
                            queue.addLast(child to "$location/$name")
                        } else if (PackageFormat.fromName(name) != null) {
                            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                            val key = if (tree.authority == "com.android.externalstorage.documents" && child.startsWith("primary:")) {
                                File(Environment.getExternalStorageDirectory(), child.substringAfter(':')).absolutePath
                            } else {
                                "${tree.authority}/$child"
                            }
                            items.putIfAbsent(key, PackageFile(uri, name, location,
                                if (it.isNull(3)) null else it.getLong(3).takeIf { size -> size >= 0 }, it.getLong(4)))
                            if (items.size >= MAX_FILES) return false
                        }
                    }
                }
            } catch (_: SecurityException) {
                readable = false
            } catch (_: IllegalArgumentException) {
                readable = false
            }
        }
        return readable
    }

    companion object {
        private const val MAX_DIRECTORIES = 30_000
        private const val MAX_FILES = 30_000
    }
}
