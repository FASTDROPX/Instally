package com.paketinstaller.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal enum class CardPhase { READING, READY, STAGING, CONFIRMING, INSTALLED, ERROR }

internal data class InstallCard(
    val id: String,
    val title: String,
    val format: PackageFormat = PackageFormat.APK,
    val packageName: String? = null,
    val icon: Bitmap? = null,
    val phase: CardPhase = CardPhase.READING,
    val progress: Float = 0f,
    val message: String? = null,
    val errorLog: String? = null,
    val sources: List<Uri> = emptyList(),
    val versions: List<VersionEntry> = emptyList(),
    val removableSources: List<PackageFile> = emptyList(),
    val hidden: Boolean = false,
    val customTitle: String? = null,
    val monochrome: Boolean = false,
    val customIcon: Boolean = false,
    val successEvent: Long = 0L,
) {
    val displayTitle get() = customTitle ?: title
}

internal class InstallHistory(private val context: Context) {
    private val preferences = context.getSharedPreferences("installer", Context.MODE_PRIVATE)
    private val icons = File(context.filesDir, "card-icons")
    var onboardingDone: Boolean
        get() = preferences.getBoolean("welcome", false)
        set(value) { preferences.edit().putBoolean("welcome", value).apply() }

    var pinnedFolders: Set<String>
        get() = preferences.getStringSet("pinnedFolders", emptySet()).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet("pinnedFolders", value).apply() }

    fun load(): List<InstallCard> {
        val items = runCatching { JSONArray(preferences.getString("history", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            runCatching {
                val item = items.getJSONObject(index)
                val id = item.getString("id")
                val packageName = item.optString("package").ifBlank { null }
                val failed = item.optBoolean("failed")
                InstallCard(
                    id, item.getString("title"), PackageFormat.valueOf(item.getString("format")), packageName,
                    icon = if (item.optBoolean("customIcon")) BitmapFactory.decodeFile(iconFile(id).path)
                        else packageName?.let(::installedIcon),
                    phase = if (failed) CardPhase.ERROR else CardPhase.INSTALLED,
                    progress = if (failed) 0f else 1f,
                    sources = item.optJSONArray("sources")?.let { array ->
                        List(array.length()) { Uri.parse(array.getString(it)) }
                    }.orEmpty(),
                    versions = item.optJSONArray("versions")?.let { history ->
                        List(history.length()) { index ->
                            val version = history.getJSONObject(index)
                            val sources = version.getJSONArray("sources")
                            VersionEntry(version.getString("label"), version.getLong("date"),
                                List(sources.length()) { Uri.parse(sources.getString(it)) })
                        }
                    }.orEmpty(),
                    hidden = item.optBoolean("hidden"),
                    message = item.optString("message").ifBlank { null },
                    errorLog = item.optString("errorLog").ifBlank { null },
                    customTitle = item.optString("customTitle").ifBlank { null },
                    customIcon = item.optBoolean("customIcon"),
                    monochrome = item.optBoolean("mono"),
                )
            }.getOrNull()
        }
    }

    suspend fun save(cards: List<InstallCard>): Boolean = withContext(Dispatchers.IO) {
        val entries = JSONArray()
        cards.filter { it.phase == CardPhase.INSTALLED || it.phase == CardPhase.ERROR }.forEach { card ->
            entries.put(JSONObject().put("id", card.id).put("package", card.packageName.orEmpty())
                .put("title", card.title).put("format", card.format.name)
                .put("failed", card.phase == CardPhase.ERROR).put("hidden", card.hidden)
                .put("sources", JSONArray(card.sources.map(Uri::toString)))
                .put("versions", JSONArray(card.versions.map { version ->
                    JSONObject().put("label", version.label).put("date", version.date)
                        .put("sources", JSONArray(version.sources.map(Uri::toString)))
                }))
                .put("message", card.message.orEmpty()).put("errorLog", card.errorLog.orEmpty())
                .put("customTitle", card.customTitle.orEmpty()).put("mono", card.monochrome)
                .put("customIcon", card.customIcon))
        }
        preferences.edit().putString("history", entries.toString()).commit()
    }

    suspend fun importIcon(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        fun decode(options: BitmapFactory.Options) =
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        if (bounds.outWidth !in 1..16384 || bounds.outHeight !in 1..16384) return@withContext null
        val options = BitmapFactory.Options().apply {
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize.coerceAtLeast(1) > 384) {
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
            }
        }
        decode(options)
    }

    suspend fun storeIcon(id: String, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        icons.mkdirs()
        val file = android.util.AtomicFile(iconFile(id))
        val stream = file.startWrite()
        try {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw java.io.IOException()
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    fun forgetIcon(id: String) { iconFile(id).delete() }
    private fun iconFile(id: String) = File(icons, "$id.png")

    @Suppress("DEPRECATION")
    private fun installedIcon(packageName: String): Bitmap? = runCatching {
        context.packageManager.getApplicationIcon(packageName).toBitmap(112, 112)
    }.getOrNull()
}

internal fun ApplicationInfo.archiveIcon(manager: PackageManager): Bitmap? =
    runCatching { loadIcon(manager).toBitmap(112, 112) }.getOrNull()

internal data class VersionEntry(
    val label: String,
    val date: Long,
    val sources: List<Uri>,
)
