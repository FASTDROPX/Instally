package com.paketinstaller.app

import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.crypto.BadPaddingException
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ApkvPayloadTest {
    // Independently generated with PBKDF2-HMAC-SHA256 and OpenSSL AES-CBC.
    private val encrypted = Base64.getDecoder().decode(
        "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh+o+/4teUoOSszNMeUFFxqqv+SL8W11d8zBxCpbiHDDeQ=="
    )

    @Test fun acceptsAValidPasswordWithUnicode() {
        val output = ByteArrayOutputStream()
        ApkvPayload.decrypt(encrypted.inputStream(), output, "Пароль архива", 1024) {}
        assertArrayEquals("PK\u0003\u0004VInstall-compatible fixture".encodeToByteArray(), output.toByteArray())
    }

    @Test(expected = BadPaddingException::class)
    fun rejectsAnIncorrectPassword() {
        ApkvPayload.decrypt(encrypted.inputStream(), ByteArrayOutputStream(), "wrong password", 1024) {}
    }

    @Test(expected = PackageInputException::class)
    fun stopsWhenTheOutputLimitIsExceeded() {
        ApkvPayload.decrypt(encrypted.inputStream(), ByteArrayOutputStream(), "Пароль архива", 5) {}
    }
}
