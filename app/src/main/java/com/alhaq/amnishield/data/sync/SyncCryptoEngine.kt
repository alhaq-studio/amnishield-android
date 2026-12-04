package com.alhaq.amnishield.data.sync

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Client-side Zero-Knowledge End-to-End Encryption (E2EE) engine shared across
 * AmniShield Android, Browser Extension, and Web Portal.
 *
 * Wire Format:
 * - KEK: PBKDF2-HMAC-SHA256 (600,000 iterations, 16-byte random salt, 256-bit key)
 * - DEK: 32 random bytes (AES-256)
 * - Wrapped DEK (`public.vault.wrapped_dek`): "v1:<iv_b64>:<ct_b64>" with AAD "vault:<userId>"
 * - Sync Record (`public.sync_records.ciphertext`): "v1:<iv_b64>:<ct_b64>" with AAD "<userId>:<recordKey>"
 */
object SyncCryptoEngine {

    const val VERSION_PREFIX = "v1"
    const val DEFAULT_KDF_ITERATIONS = 600_000
    const val MIN_KDF_ITERATIONS = 100_000
    const val MAX_KDF_ITERATIONS = 2_000_000

    private const val SALT_BYTES = 16
    private const val DEK_BYTES = 32
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_ALGORITHM = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    fun generateDek(): ByteArray = ByteArray(DEK_BYTES).also { secureRandom.nextBytes(it) }

    fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun decodeBase64(encoded: String): ByteArray {
        val clean = encoded.trim()
        require(clean.isNotEmpty()) { "Base64 input must not be empty" }
        return Base64.getDecoder().decode(clean)
    }

    fun deriveKek(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = DEFAULT_KDF_ITERATIONS
    ): ByteArray {
        require(passphrase.isNotEmpty()) { "Sync passphrase must not be empty" }
        require(salt.size >= 8) { "KDF salt must be at least 8 bytes" }
        val boundedIterations = iterations.coerceIn(MIN_KDF_ITERATIONS, MAX_KDF_ITERATIONS)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, boundedIterations, DEK_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun wrapDek(dek: ByteArray, kek: ByteArray, userId: String): String {
        require(dek.size == DEK_BYTES) { "DEK must be 32 bytes" }
        require(kek.size == DEK_BYTES) { "KEK must be 32 bytes" }
        require(userId.isNotBlank()) { "userId must not be blank" }
        val aad = "vault:${userId.trim()}".toByteArray(Charsets.UTF_8)
        return encryptAesGcm(dek, kek, aad)
    }

    fun unwrapDek(wrappedDek: String, kek: ByteArray, userId: String): ByteArray {
        require(kek.size == DEK_BYTES) { "KEK must be 32 bytes" }
        require(userId.isNotBlank()) { "userId must not be blank" }
        val aad = "vault:${userId.trim()}".toByteArray(Charsets.UTF_8)
        val raw = decryptAesGcm(wrappedDek, kek, aad)
        if (raw.size != DEK_BYTES) {
            throw GeneralSecurityException("Unwrapped DEK has invalid length (${raw.size})")
        }
        return raw
    }

    fun encryptRecord(
        plaintextJson: String,
        dek: ByteArray,
        userId: String,
        recordKey: String
    ): String {
        require(dek.size == DEK_BYTES) { "DEK must be 32 bytes" }
        require(userId.isNotBlank() && recordKey.isNotBlank()) { "AAD components must not be blank" }
        val aad = "${userId.trim()}:${recordKey.trim()}".toByteArray(Charsets.UTF_8)
        return encryptAesGcm(plaintextJson.toByteArray(Charsets.UTF_8), dek, aad)
    }

    fun decryptRecord(
        envelope: String,
        dek: ByteArray,
        userId: String,
        recordKey: String
    ): String {
        require(dek.size == DEK_BYTES) { "DEK must be 32 bytes" }
        require(userId.isNotBlank() && recordKey.isNotBlank()) { "AAD components must not be blank" }
        val aad = "${userId.trim()}:${recordKey.trim()}".toByteArray(Charsets.UTF_8)
        val plaintext = decryptAesGcm(envelope, dek, aad)
        return String(plaintext, Charsets.UTF_8)
    }

    fun isEncryptedEnvelope(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val parts = value.trim().split(':')
        return parts.size == 3 && parts[0] == VERSION_PREFIX && parts[1].isNotBlank() && parts[2].isNotBlank()
    }

    private fun encryptAesGcm(plaintext: ByteArray, keyBytes: ByteArray, aad: ByteArray): String {
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return "$VERSION_PREFIX:${encodeBase64(iv)}:${encodeBase64(ciphertext)}"
    }

    private fun decryptAesGcm(envelope: String, keyBytes: ByteArray, aad: ByteArray): ByteArray {
        val parts = envelope.trim().split(':')
        if (parts.size != 3 || parts[0] != VERSION_PREFIX) {
            throw GeneralSecurityException("Unsupported ciphertext envelope format")
        }
        val iv = decodeBase64(parts[1])
        val ciphertext = decodeBase64(parts[2])
        if (iv.size != IV_BYTES || ciphertext.size < 16) {
            throw GeneralSecurityException("Malformed AES-GCM envelope parameters")
        }
        val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }
}
