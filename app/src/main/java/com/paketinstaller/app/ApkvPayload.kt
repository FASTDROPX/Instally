package com.paketinstaller.app

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal class ApkvPasswordRequired(val file: PackageFile, val rejected: Boolean = false) : Exception()
internal class AabConversionRequired : Exception()

internal object ApkvPayload {
    const val MARKER = ".apkv_enc"
    const val PAYLOAD = "payload.enc"
    const val MANIFEST = "manifest.enc"

    // VInstall's password-protected format prefixes each encrypted entry with a salt and an IV.
    fun decrypt(input: InputStream, output: OutputStream, password: String, limit: Long, checkActive: () -> Unit) {
        val stream = DataInputStream(input)
        val salt = ByteArray(16).also(stream::readFully)
        val iv = ByteArray(16).also(stream::readFully)
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        try {
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        } finally {
            key.fill(0)
        }
        var size = 0L
        fun write(bytes: ByteArray?) {
            if (bytes == null) return
            size += bytes.size
            if (size > limit) throw PackageInputException(R.string.large_apkv)
            output.write(bytes)
        }
        val buffer = ByteArray(128 * 1024)
        while (true) {
            checkActive()
            val count = stream.read(buffer)
            if (count < 0) break
            write(cipher.update(buffer, 0, count))
        }
        write(cipher.doFinal())
    }
}
