package com.paketinstaller.app

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

internal enum class ThemeMode(val label: Int) {
    SYSTEM(R.string.system), LIGHT(R.string.light), DARK(R.string.dark);

    fun isDark(systemDark: Boolean) = this == DARK || this == SYSTEM && systemDark
}

internal enum class Accent(val label: Int, val rgb: Long) {
    MONET(R.string.monet, 0), GREEN(R.string.green, 0xFF5BA36C), BLUE(R.string.blue, 0xFF568AD6),
    PURPLE(R.string.purple, 0xFF9677D6), PINK(R.string.pink, 0xFFD477A3), ORANGE(R.string.orange, 0xFFE39049),
    TEAL(R.string.teal, 0xFF3C9D9B),
}

internal data class PaketPreferences(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val amoled: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val avatarSuccess: Boolean = false,
    val accent: Accent = Accent.MONET,
    val autoAdvance: Boolean = true,
    val vibrateOnSuccess: Boolean = true,
)

internal class PreferenceStore(context: Context) {
    private val local = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = PaketPreferences(
        theme = ThemeMode.entries.firstOrNull { it.name == local.getString("theme", null) }
            ?: if (local.getString("theme", null) == "AMOLED") ThemeMode.DARK else ThemeMode.SYSTEM,
        amoled = local.getBoolean("amoled", local.getString("theme", null) == "AMOLED"),
        language = AppLanguage.entries.firstOrNull { it.name == local.getString("language", null) } ?: AppLanguage.SYSTEM,
        avatarSuccess = local.getBoolean("avatarSuccess", false),
        accent = Accent.entries.firstOrNull { it.name == local.getString("accent", null) } ?: Accent.MONET,
        autoAdvance = local.getBoolean("autoAdvance", true),
        vibrateOnSuccess = local.getBoolean("vibrateOnSuccess", true),
    )

    fun save(value: PaketPreferences) {
        local.edit().putString("theme", value.theme.name).putString("accent", value.accent.name)
            .putBoolean("amoled", value.amoled).putString("language", value.language.name)
            .putBoolean("avatarSuccess", value.avatarSuccess).putBoolean("autoAdvance", value.autoAdvance)
            .putBoolean("vibrateOnSuccess", value.vibrateOnSuccess).apply()
    }
}

internal enum class AppLanguage(val tag: String?, val nativeName: String) {
    SYSTEM(null, ""), RU("ru", "Русский"), EN("en", "English"), FR("fr", "Français"),
    DE("de", "Deutsch"), ZH("zh-Hans", "简体中文");

    fun wrap(context: Context): Context {
        val locale = tag?.let(Locale::forLanguageTag) ?: return context
        val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(config)
    }
}
