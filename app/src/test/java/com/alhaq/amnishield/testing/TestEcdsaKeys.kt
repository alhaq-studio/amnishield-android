package com.alhaq.amnishield.testing

import com.alhaq.amnishield.premium.LicensePayload
import com.google.gson.Gson
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Runtime ephemeral NIST P-256 (secp256r1) ECDSA keypair fixture for unit tests.
 * No static private keys are stored in source control.
 */
object TestEcdsaKeys {
    val keyPair: KeyPair by lazy { generateKeyPair() }
    val privateKey: PrivateKey get() = keyPair.private
    val publicKey: PublicKey get() = keyPair.public

    val publicKeyBase64: String by lazy {
        Base64.getEncoder().encodeToString(publicKey.encoded)
    }

    val keyring: Map<Int, String> by lazy {
        mapOf(1 to publicKeyBase64)
    }

    fun generateKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        return generator.generateKeyPair()
    }

    fun signBytes(data: ByteArray, key: PrivateKey = privateKey): ByteArray {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(key)
        signer.update(data)
        return signer.sign()
    }

    fun signLicenseJson(payloadJson: String, key: PrivateKey = privateKey): String {
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val payloadBase64 = Base64.getEncoder().encodeToString(payloadBytes)
        val signatureBase64 = Base64.getEncoder().encodeToString(signBytes(payloadBytes, key))
        return "$payloadBase64.$signatureBase64"
    }

    fun signLicensePayload(payload: LicensePayload, key: PrivateKey = privateKey): String {
        return signLicenseJson(Gson().toJson(payload), key)
    }
}
