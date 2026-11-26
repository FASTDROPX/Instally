package com.paketinstaller.app

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads the fields needed to choose APKs. Android verifies the package during installation. */
object BinaryManifest {
    private const val XML = 0x0003
    private const val STRING_POOL = 0x0001
    private const val START_ELEMENT = 0x0102
    private const val UTF8_FLAG = 0x100
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_BOOLEAN = 0x12
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

    fun read(bytes: ByteArray): ApkManifest {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(at: Int) = buffer.getShort(at).toInt() and 0xffff
        fun valid(condition: Boolean) {
            if (!condition) throw PackageInputException(R.string.apk_manifest_error)
        }

        valid(bytes.size >= 8 && u16(0) == XML)
        val limit = buffer.getInt(4)
        var offset = u16(2)
        valid(offset >= 8 && limit in offset..bytes.size)
        var pool: StringPool? = null
        var manifest: ApkManifest? = null
        while (offset <= limit - 8) {
            val type = u16(offset)
            val header = u16(offset + 2)
            val size = buffer.getInt(offset + 4)
            valid(header >= 8 && size in header..(limit - offset))
            if (type == STRING_POOL) {
                pool = StringPool(buffer, offset, header, size)
            } else if (type == START_ELEMENT) {
                val strings = pool ?: throw PackageInputException(R.string.manifest_no_strings)
                val element = offset + header
                valid(size - header >= 20)
                val tag = strings.get(buffer.getInt(element + 4))
                if (tag == "manifest" || tag == "uses-sdk" || tag == "uses-split") {
                    val start = u16(element + 8)
                    val stride = u16(element + 10)
                    val count = u16(element + 12)
                    valid(start >= 20 && stride >= 20 && start <= size - header &&
                        count <= (size - header - start) / stride)
                    val attributes = buildMap {
                        repeat(count) { index ->
                            val at = element + start + index * stride
                            val name = strings.get(buffer.getInt(at + 4)) ?: return@repeat
                            val raw = buffer.getInt(at + 8)
                            val typeAt = buffer.get(at + 15).toInt() and 0xff
                            val data = buffer.getInt(at + 16)
                            val text = strings.get(raw) ?: if (typeAt == TYPE_STRING) strings.get(data) else null
                            put(name, Attribute(typeAt, data, text))
                        }
                    }
                    when (tag) {
                        "manifest" -> {
                            val name = attributes["package"]?.text.orEmpty()
                            valid(name.length <= 255 && packagePattern.matches(name))
                            val low = attributes["versionCode"]?.integer()?.toLong() ?: 0L
                            val high = attributes["versionCodeMajor"]?.integer()?.toLong() ?: 0L
                            manifest = ApkManifest(
                                packageName = name,
                                split = attributes["split"]?.text?.takeUnless(String::isBlank),
                                versionCode = (high shl 32) or (low and 0xffffffff),
                                versionName = attributes["versionName"]?.text,
                                minSdk = null,
                                configForSplit = attributes["configForSplit"]?.text,
                                feature = attributes["isFeatureSplit"]?.boolean() == true,
                                usesSplit = null,
                            )
                        }
                        "uses-sdk" -> manifest = manifest?.copy(minSdk = attributes["minSdkVersion"]?.integer())
                        "uses-split" -> manifest = manifest?.copy(usesSplit = attributes["name"]?.text)
                    }
                }
            }
            offset += size
        }
        return manifest ?: throw PackageInputException(R.string.manifest_missing)
    }

    private data class Attribute(val type: Int, val data: Int, val text: String?) {
        fun integer() = if (type in TYPE_INT_DEC..0x11) data else text?.toIntOrNull()
        fun boolean() = if (type == TYPE_INT_BOOLEAN) data != 0 else text == "true"
    }

    private class StringPool(
        private val buffer: ByteBuffer,
        private val start: Int,
        header: Int,
        size: Int,
    ) {
        private val end = start + size
        private val table = start + header
        private val count: Int
        private val content: Int
        private val utf8: Boolean

        init {
            check(header >= 28)
            count = buffer.getInt(start + 8)
            utf8 = (buffer.getInt(start + 16) and UTF8_FLAG) != 0
            val stringsStart = buffer.getInt(start + 20)
            check(count in 0..((size - header) / 4) && stringsStart in header..size)
            check(count <= (stringsStart - header) / 4)
            content = start + stringsStart
        }

        fun get(index: Int): String? {
            if (index == -1) return null
            check(index in 0 until count)
            val relative = buffer.getInt(table + index * 4)
            check(relative in 0 until end - content)
            val position = content + relative
            val value = if (utf8) {
                val (_, next) = read8(position)
                read8(next)
            } else {
                read16(position)
            }
            val (length, dataStart) = value
            val bytesPerUnit = if (utf8) 1 else 2
            check(length >= 0 && length <= (end - dataStart) / bytesPerUnit)
            val bytes = ByteArray(length * bytesPerUnit)
            val copy = buffer.duplicate()
            copy.position(dataStart)
            copy.get(bytes)
            return String(bytes, if (utf8) Charsets.UTF_8 else Charsets.UTF_16LE)
        }

        private fun read8(position: Int): Pair<Int, Int> {
            check(position < end)
            val first = buffer.get(position).toInt() and 0xff
            if (first and 0x80 == 0) return first to position + 1
            check(position + 1 < end)
            return (((first and 0x7f) shl 8) or (buffer.get(position + 1).toInt() and 0xff)) to position + 2
        }

        private fun read16(position: Int): Pair<Int, Int> {
            check(position <= end - 2)
            val first = buffer.getShort(position).toInt() and 0xffff
            if (first and 0x8000 == 0) return first to position + 2
            check(position <= end - 4)
            return (((first and 0x7fff) shl 16) or (buffer.getShort(position + 2).toInt() and 0xffff)) to position + 4
        }
    }
}
