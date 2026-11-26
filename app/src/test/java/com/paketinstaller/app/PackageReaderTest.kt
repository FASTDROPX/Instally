package com.paketinstaller.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.util.Locale

class PackageReaderTest {
    @Test fun readsAnAaptCompiledManifest() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/fixture-android-manifest.bin")).use { it.readBytes() }
        val manifest = BinaryManifest.read(bytes)
        assertEquals("com.paketinstaller.fixture", manifest.packageName)
        assertEquals((2L shl 32) + 42L, manifest.versionCode)
        assertEquals("1.2", manifest.versionName)
        assertEquals(28, manifest.minSdk)
        assertNull(manifest.split)
    }

    @Test(expected = PackageInputException::class)
    fun rejectsTruncatedManifest() {
        BinaryManifest.read(byteArrayOf(3, 0, 8, 0, 32, 0, 0, 0))
    }

    @Test fun choosesOneAbiAndDensityAndOnlyMatchingLanguages() {
        val files = listOf(null, "config.arm64_v8a", "config.armeabi_v7a", "config.hdpi",
            "config.xhdpi", "config.en", "config.en_rUS", "config.fr", "editor", "editor.config.xhdpi")
            .map { part(it, feature = it == "editor") }
        val selected = chooseLegacySplits(files, DeviceProfile(listOf("arm64-v8a", "armeabi-v7a"), 320, listOf(Locale.US)))
        assertEquals(setOf(null, "config.arm64_v8a", "config.xhdpi", "config.en_rUS", "editor", "editor.config.xhdpi"),
            selected.map { it.manifest.split }.toSet())
    }

    @Test fun changingLanguageAndDensityKeepsBaseAndSupportedArchitecture() {
        val parts = listOf(null, "config.arm64_v8a", "config.x86_64", "config.hdpi",
            "config.xhdpi", "config.en", "config.fr").map { part(it) }
        val options = checkNotNull(LegacyVariants.create(parts, DeviceProfile(listOf("x86_64"), 320, listOf(Locale.US))))
        assertEquals(setOf("en", "fr"), options.languages.toSet())
        assertEquals(setOf(240, 320), options.densityOptions.map { it.second }.toSet())
        assertEquals(listOf(null, "config.x86_64", "config.hdpi", "config.fr"),
            options.select("fr", 240, sdk = 36).map { it.manifest.split })
    }

    @Test(expected = PackageInputException::class)
    fun rejectsAnArchiveWithoutSupportedAbi() {
        chooseLegacySplits(listOf(part(null), part("config.arm64_v8a")),
            DeviceProfile(listOf("x86_64"), 320, listOf(Locale.US)))
    }

    @Test fun matchesTheDeviceAgainstAnOfficialBundletoolTable() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/fixture-toc.pb")).use { it.readBytes() }
        val device = DeviceProfile(listOf("x86_64"), 420, listOf(Locale.forLanguageTag("ru-RU")))
        assertEquals(setOf("splits/base-master_2.apk", "splits/base-ru_2.apk"),
            chooseBundleApks(bytes, 36, device, emptyList()).toSet())
    }

    @Test fun highlightsWordsInsideNamesAndPathsIgnoringCase() {
        val terms = searchTerms("WIDGETS PRO.ru")
        assertEquals(listOf("WIDGETS", "PRO", "ru"), terms)
        val filename = "MaterialYouWidgets-Pro_ru.apk"
        assertEquals(listOf("Widgets", "Pro", "ru"),
            matchRanges(filename, terms).map(filename::substring))
        val folder = "Download/AndroidTools"
        assertEquals(listOf("Tools"), matchRanges(folder, searchTerms("tools")).map(folder::substring))
    }

    @Test fun findsPaketWithOneExtraLetterInSearch() {
        assertEquals(listOf(0..4), matchRanges("Paket-0.3.2.apk", searchTerms("Packet")))
        assertEquals(emptyList<IntRange>(), matchRanges("Paket-0.3.2.apk", searchTerms("Locker")))
    }

    @Test fun comparesAndroidVersionCodesWithoutComparingDisplayLabels() {
        assertEquals(VersionRelation.UPDATE, VersionRelation.of(10, 9))
        assertEquals(VersionRelation.SAME, VersionRelation.of(10, 10))
        assertEquals(VersionRelation.OLDER, VersionRelation.of(9, 10))
    }

    @Test fun recognizesPackageFileNamesIgnoringCase() {
        assertEquals(PackageFormat.APK, PackageFormat.fromName("app.APK"))
        assertEquals(PackageFormat.APKS, PackageFormat.fromName("app.ApKs"))
        assertEquals(PackageFormat.XAPK, PackageFormat.fromName("a.b.XAPK"))
        assertEquals(PackageFormat.APKM, PackageFormat.fromName("app.apkm"))
        assertEquals(PackageFormat.APKV, PackageFormat.fromName("app.apkv"))
        assertEquals(PackageFormat.APK_PLUS, PackageFormat.fromName("app.APK+"))
        assertEquals(PackageFormat.APK_PLUS, PackageFormat.fromName("app.apkplus"))
        assertEquals(PackageFormat.AAB, PackageFormat.fromName("app.aab"))
        assertEquals(PackageFormat.ZIP, PackageFormat.fromName("app.zip"))
        assertEquals(PackageFormat.OTHER, PackageFormat.fromName("app.sai"))
        assertNull(PackageFormat.fromName("app.exe"))
    }

    private fun part(split: String?, feature: Boolean = false): ApkPart =
        ApkPart(File("${split ?: "base"}.apk"), ApkManifest("com.example.archive", split, 1, null, 28, null, feature, null))
}
