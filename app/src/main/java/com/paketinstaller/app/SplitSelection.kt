package com.paketinstaller.app

import java.util.Locale
import kotlin.math.ln

data class DeviceProfile(val abis: List<String>, val density: Int, val locales: List<Locale>)

private val abiNames = setOf("armeabi", "armeabi_v7a", "arm64_v8a", "x86", "x86_64", "mips", "mips64", "riscv64")
private val densities = mapOf("ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240, "xhdpi" to 320,
    "xxhdpi" to 480, "xxxhdpi" to 640)
private val languageTag = Regex("[a-z]{2,3}(?:_r[A-Z]{2}|[-_][A-Z]{2})?|b\\+[a-z]{2,3}(?:\\+[A-Za-z0-9]{2,8})+")

fun chooseLegacySplits(parts: List<ApkPart>, device: DeviceProfile): List<ApkPart> {
    val configurations = parts.filter { part ->
        val meta = part.manifest
        meta.split != null && !meta.feature &&
            (meta.configForSplit != null || meta.split.startsWith("config.") || ".config." in meta.split)
    }
    val selected = (parts - configurations.toSet()).toMutableList()
    val normalizedAbis = device.abis.map { it.replace('-', '_') }
    fun qualifier(part: ApkPart) = part.manifest.split.orEmpty().substringAfterLast('.')
    val groups = configurations.groupBy { part ->
        part.manifest.configForSplit ?: part.manifest.split.orEmpty().substringBefore(".config.", "")
    }
    for (group in groups.values) {
        val abis = group.filter { qualifier(it) in abiNames }
        if (abis.isNotEmpty()) {
            val preferred = normalizedAbis.firstNotNullOfOrNull { abi -> abis.firstOrNull { qualifier(it) == abi } }
                ?: throw PackageInputException(R.string.unsupported_abi)
            selected.add(preferred)
        }
        val byDensity = group.filter { qualifier(it) in densities }
        byDensity.minByOrNull { part ->
            val density = densities.getValue(qualifier(part))
            val ratio = density.toDouble() / device.density.coerceAtLeast(1)
            kotlin.math.abs(ln(ratio)) + if (ratio < 1.0) 0.06 else 0.0
        }?.let(selected::add)
        val localeParts = group.filter { languageTag.matches(qualifier(it)) && qualifier(it) !in abiNames && qualifier(it) !in densities }
        for (locale in device.locales) {
            val best = localeParts.maxByOrNull { localeScore(qualifier(it), locale) } ?: continue
            if (localeScore(qualifier(best), locale) > 0 && best !in selected) selected.add(best)
        }
        selected.addAll(group - abis.toSet() - byDensity.toSet() - localeParts.toSet())
    }
    return selected
}

private fun localeScore(qualifier: String, device: Locale): Int {
    val locale = splitLocale(qualifier)
    if (locale.language != device.language) return 0
    if (locale.script.isNotEmpty() && device.script.isNotEmpty() && locale.script != device.script) return 0
    if (locale.country.isNotEmpty() && locale.country != device.country) return 0
    return 1 + (if (locale.script.isNotEmpty() && locale.script == device.script) 1 else 0) +
        (if (locale.country.isNotEmpty()) 2 else 0)
}

data class LegacyVariants(
    private val parts: List<ApkPart>,
    private val device: DeviceProfile,
    val languages: List<String>,
    val densityOptions: List<Pair<String, Int>>,
) {
    fun select(language: String?, density: Int?, sdk: Int): List<ApkPart> {
        val locales = language?.let { listOf(splitLocale(it)) } ?: device.locales
        val selected = chooseLegacySplits(parts, device.copy(locales = locales, density = density ?: device.density))
        val names = selected.mapNotNull { it.manifest.split }.toSet()
        if (selected.any { part ->
            part.manifest.minSdk?.let { it > sdk } == true ||
                listOfNotNull(part.manifest.usesSplit, part.manifest.configForSplit).any { it.isNotEmpty() && it !in names }
        }) {
            throw PackageInputException(R.string.unsupported_parts)
        }
        return selected.sortedBy { it.manifest.split != null }
    }

    companion object {
        fun create(parts: List<ApkPart>, device: DeviceProfile): LegacyVariants? {
            val qualifiers = parts.mapNotNull { part ->
                val split = part.manifest.split ?: return@mapNotNull null
                if (part.manifest.feature || (part.manifest.configForSplit == null &&
                        !split.startsWith("config.") && ".config." !in split)) return@mapNotNull null
                split.substringAfterLast('.')
            }.distinct()
            val languages = qualifiers.filter { it !in abiNames && it !in densities && languageTag.matches(it) }
                .sortedBy(::languageLabel)
            val levels = densities.filterKeys { it in qualifiers }.toList()
            return if (languages.isEmpty() && levels.isEmpty()) null else LegacyVariants(parts, device, languages, levels)
        }
    }
}

private fun splitLocale(qualifier: String): Locale {
    val tag = qualifier.removePrefix("b+").replace('+', '-').replace("_r", "-").replace('_', '-')
    return Locale.forLanguageTag(tag)
}

internal fun languageLabel(qualifier: String): String = splitLocale(qualifier).getDisplayName(Locale.getDefault())
    .ifBlank { qualifier }
