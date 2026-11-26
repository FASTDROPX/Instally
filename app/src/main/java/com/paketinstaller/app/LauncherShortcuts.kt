package com.paketinstaller.app

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon

internal class LauncherShortcuts(private val context: Context) {
    private val manager = context.getSystemService(ShortcutManager::class.java)

    fun pin(card: InstallCard, title: String, monochrome: Boolean, bitmap: Bitmap?): Boolean {
        val shortcuts = manager ?: return false
        if (!shortcuts.isRequestPinShortcutSupported) return false
        val info = build(card, title, monochrome, bitmap) ?: return false
        if (shortcuts.pinnedShortcuts.any { it.id == info.id }) {
            return shortcuts.updateShortcuts(listOf(info))
        }
        return shortcuts.requestPinShortcut(info, null)
    }

    fun update(card: InstallCard) {
        val shortcuts = manager ?: return
        if (shortcuts.pinnedShortcuts.none { it.id == shortcutId(card) }) return
        build(card, card.displayTitle, card.monochrome, card.icon)?.let {
            shortcuts.updateShortcuts(listOf(it))
        }
    }

    fun disable(card: InstallCard) {
        val shortcuts = manager ?: return
        val id = shortcutId(card)
        if (shortcuts.pinnedShortcuts.any { it.id == id }) {
            shortcuts.disableShortcuts(listOf(id), "Приложение удалено")
        }
    }

    private fun build(card: InstallCard, title: String, monochrome: Boolean, bitmap: Bitmap?): ShortcutInfo? {
        val packageName = card.packageName ?: return null
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return null
        // The SDK accepts either a resource with a monochrome layer or an adaptive bitmap.
        val icon = if (monochrome || bitmap == null) Icon.createWithResource(context, R.mipmap.ic_launcher)
            else adaptiveIcon(bitmap)
        return ShortcutInfo.Builder(context, shortcutId(card))
            .setShortLabel(title.trim().take(40).ifBlank { card.title })
            .setIcon(icon)
            .setIntent(intent)
            .build()
    }

    private fun shortcutId(card: InstallCard) = "paket:${card.packageName}"

    private fun adaptiveIcon(bitmap: Bitmap): Icon {
        val output = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(0xFF242B2F.toInt())
        val badge = RectF(24f, 24f, 120f, 120f)
        canvas.drawBitmap(bitmap, null, badge, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return Icon.createWithAdaptiveBitmap(output)
    }
}
