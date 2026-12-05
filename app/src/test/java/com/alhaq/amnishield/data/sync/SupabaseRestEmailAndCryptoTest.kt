package com.alhaq.amnishield.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class SupabaseRestEmailAndCryptoTest {

    @Test
    fun encryptPayloadWithDekOrPlain_encryptsWithAesGcmAndNeverLeaksRawDek() {
        val rest = SupabaseRest()
        val rawKey = ByteArray(32) { idx -> (idx + 1).toByte() }
        val dekB64 = Base64.getEncoder().encodeToString(rawKey)
        val payload = """{"username":"Habib","goal_minutes":180,"email":"habib@alhaq.uk"}"""

        val result = rest.encryptPayloadWithDekOrPlain(dekB64, payload)

        assertTrue(result.startsWith("enc:"))
        assertFalse(result.contains(dekB64))
        assertFalse(result.contains("habib@alhaq.uk"))

        val parts = result.split(":")
        assertEquals(3, parts.size)
        val iv = Base64.getDecoder().decode(parts[1])
        val ct = Base64.getDecoder().decode(parts[2])
        assertEquals(12, iv.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(rawKey, "AES"),
            GCMParameterSpec(128, iv)
        )
        val decrypted = String(cipher.doFinal(ct), StandardCharsets.UTF_8)
        assertEquals(payload, decrypted)
    }

    @Test
    fun encryptPayloadWithDekOrPlain_fallsBackToPlainWhenDekMissingOrMalformed() {
        val rest = SupabaseRest()
        val payload = """{"username":"Guardian"}"""

        val nullResult = rest.encryptPayloadWithDekOrPlain(null, payload)
        assertTrue(nullResult.startsWith("plain:"))
        val decodedNull = String(
            Base64.getDecoder().decode(nullResult.removePrefix("plain:")),
            StandardCharsets.UTF_8
        )
        assertEquals(payload, decodedNull)

        val invalidKeyResult = rest.encryptPayloadWithDekOrPlain("not-valid-aes-key", payload)
        assertTrue(invalidKeyResult.startsWith("plain:"))
        assertFalse(invalidKeyResult.contains("not-valid-aes-key"))
    }
}
