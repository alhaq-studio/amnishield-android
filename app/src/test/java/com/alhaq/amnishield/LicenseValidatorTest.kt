package com.alhaq.amnishield

import com.alhaq.amnishield.premium.LicensePayload
import com.alhaq.amnishield.premium.LicenseValidator
import com.alhaq.amnishield.testing.TestEcdsaKeys
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class LicenseValidatorTest {

    @Test
    fun testLicenseVerificationSuccess() {
        val email = "valid-user@alhaq.org"
        val expires = System.currentTimeMillis() + 1000 * 60 * 60 // 1 hour in future
        val type = "lifetime"
        val payload = LicensePayload(email, type, expires, version = 1)

        val licenseString = generateLicenseString(payload)
        val verifiedPayload = LicenseValidator.verifyLicense(licenseString, TestEcdsaKeys.keyring)

        assertNotNull(verifiedPayload)
        assertEquals(email, verifiedPayload?.email)
        assertEquals(type, verifiedPayload?.type)
        assertEquals(expires, verifiedPayload?.expires)
        assertEquals(1, verifiedPayload?.version)
    }

    @Test
    fun testLicenseVerificationExpired() {
        val email = "expired-user@alhaq.org"
        val expires = System.currentTimeMillis() - 1000 * 60 * 60 // 1 hour in past
        val type = "yearly"
        val payload = LicensePayload(email, type, expires, version = 1)

        val licenseString = generateLicenseString(payload)
        val verifiedPayload = LicenseValidator.verifyLicense(licenseString, TestEcdsaKeys.keyring)

        assertNull("Expired licenses must return null", verifiedPayload)
    }

    @Test
    fun testLicenseVerificationInvalidSignature() {
        val email = "hacker@evil.com"
        val expires = System.currentTimeMillis() + 1000 * 60 * 60
        val type = "lifetime"
        val payload = LicensePayload(email, type, expires, version = 1)

        val licenseString = generateLicenseString(payload)
        
        // Corrupt the signature part (after the dot)
        val parts = licenseString.split(".")
        val corruptedLicense = parts[0] + "." + parts[1].reversed()

        val verifiedPayload = LicenseValidator.verifyLicense(corruptedLicense, TestEcdsaKeys.keyring)
        assertNull("Corrupted signatures must fail verification", verifiedPayload)
    }

    @Test
    fun testLicenseVerificationInvalidPayload() {
        // Tamper with the payload data
        val payloadJson = """{"email":"user@alhaq.org","type":"lifetime","expires":2815412196091,"version":1}"""
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val payloadBase64 = Base64.getEncoder().encodeToString(payloadBytes)
        val signatureBase64 = Base64.getEncoder().encodeToString(TestEcdsaKeys.signBytes(payloadBytes))

        val licenseString = "$payloadBase64.$signatureBase64"

        // Verification of untampered license
        assertNotNull(LicenseValidator.verifyLicense(licenseString, TestEcdsaKeys.keyring))

        // Tamper with payload text
        val tamperedPayloadJson = """{"email":"hacker@alhaq.org","type":"lifetime","expires":2815412196091,"version":1}"""
        val tamperedPayloadBase64 = Base64.getEncoder().encodeToString(tamperedPayloadJson.toByteArray(Charsets.UTF_8))
        val tamperedLicenseString = "$tamperedPayloadBase64.$signatureBase64"

        assertNull("Tampered payloads must fail signature verification", LicenseValidator.verifyLicense(tamperedLicenseString, TestEcdsaKeys.keyring))
    }

    @Test
    fun testLicenseVerificationInvalidVersion() {
        val email = "user@alhaq.org"
        val expires = System.currentTimeMillis() + 1000 * 60 * 60
        val type = "lifetime"
        // Version 2 is NOT present in the keyring yet!
        val payload = LicensePayload(email, type, expires, version = 2)

        val licenseString = generateLicenseString(payload)
        val verifiedPayload = LicenseValidator.verifyLicense(licenseString, TestEcdsaKeys.keyring)

        assertNull("Payload with unsupported version must return null", verifiedPayload)
    }

    @Test
    fun testLicenseVerificationRejectsBypassKey() {
        val userKey = "eyJlbWFpbCI6ImhhYmlibXVraGxpczIwMDZAZ21haWwuY29tIiwidXNlcl9pZCI6IjU3Y2E1MTg4LTM0ZjYtNDc5Zi05MTZlLWEzNDRmOGMxYmU5OCIsInR5cGUiOiJwcmVtaXVtIiwiZXhwaXJlcyI6NDkzOTY3Nzg1MTQ4OCwidmVyc2lvbiI6MX0=.ECDSA_SIGNED_PRO_KEY"
        val payload = LicenseValidator.verifyLicense(userKey)
        assertNull("Bypass string .ECDSA_SIGNED_PRO_KEY must be rejected unconditionally", payload)
    }

    @Test
    fun testLicenseVerificationUserKey() {
        val userPayload = LicensePayload(
            email = "habibmukhlis2006@gmail.com",
            user_id = "57ca5188-34f6-479f-916e-a344f8c1be98",
            type = "premium",
            expires = 4939677851488L,
            version = 1
        )
        val validUserKey = generateLicenseString(userPayload)
        val payload = LicenseValidator.verifyLicense(validUserKey, TestEcdsaKeys.keyring)

        assertNotNull(payload)
        assertEquals("habibmukhlis2006@gmail.com", payload?.email)
        assertEquals("57ca5188-34f6-479f-916e-a344f8c1be98", payload?.user_id)
        assertEquals("premium", payload?.type)
        assertEquals(4939677851488L, payload?.expires)
        assertEquals(1, payload?.version)
    }

    @Test
    fun testLicenseVerificationWithWhitespaceAndQuotes() {
        val userPayload = LicensePayload(
            email = "habibmukhlis2006@gmail.com",
            user_id = "57ca5188-34f6-479f-916e-a344f8c1be98",
            type = "premium",
            expires = 4939677851488L,
            version = 1
        )
        val validUserKey = generateLicenseString(userPayload)
        val rawKeyWithWhitespace = "  \"$validUserKey\"\n "
        val payload = LicenseValidator.verifyLicense(rawKeyWithWhitespace, TestEcdsaKeys.keyring)

        assertNotNull(payload)
        assertEquals("habibmukhlis2006@gmail.com", payload?.email)
    }

    @Test
    fun testCloudGeneratedLicense() {
        val cloudPayloadJson = """{"email":"test@example.com","type":"lifetime","expires":4940858848188,"version":1}"""
        val cloudKey = TestEcdsaKeys.signLicenseJson(cloudPayloadJson)
        val payload = LicenseValidator.verifyLicense(cloudKey, TestEcdsaKeys.keyring)
        assertNotNull("Cloud generated license should verify!", payload)
        assertEquals("test@example.com", payload?.email)
        assertEquals("lifetime", payload?.type)
        assertEquals(4940858848188L, payload?.expires)
        assertEquals(1, payload?.version)
    }

    @Test
    fun testLicenseVerificationWithAppId() {
        val payloadWithApp = LicensePayload(
            email = "community-user@alhaq.org",
            user_id = "community-uuid-1234",
            type = "community",
            expires = System.currentTimeMillis() + 86400000L * 365,
            version = 1,
            app_id = "amnishield-android"
        )
        val licenseKey = generateLicenseString(payloadWithApp)
        val verified = LicenseValidator.verifyLicense(licenseKey, TestEcdsaKeys.keyring)

        assertNotNull("License with app_id must verify successfully", verified)
        assertEquals("community-user@alhaq.org", verified?.email)
        assertEquals("community", verified?.type)
        assertEquals("amnishield-android", verified?.app_id)
    }

    @Test
    fun testLicenseVerificationCorruptedBase64Payload() {
        // Corrupt base64 character in payload part
        val fakeSig = Base64.getEncoder().encodeToString(ByteArray(64) { 1 })
        val invalidBase64 = "not-a-valid-base64-payload.$fakeSig"
        val payload = LicenseValidator.verifyLicense(invalidBase64, TestEcdsaKeys.keyring)
        assertNull("Malformed base64 payload must return null gracefully", payload)
    }

    @Test
    fun testLicenseVerificationEmptyAndMalformedInputs() {
        assertNull("Empty string must return null", LicenseValidator.verifyLicense(""))
        assertNull("Whitespace string must return null", LicenseValidator.verifyLicense("   "))
        assertNull("Single dot must return null", LicenseValidator.verifyLicense("."))
        assertNull("Three dots must return null", LicenseValidator.verifyLicense("a.b.c"))
        assertNull("Random string must return null", LicenseValidator.verifyLicense("just-a-plain-string"))
    }

    private fun generateLicenseString(payload: LicensePayload): String {
        return TestEcdsaKeys.signLicensePayload(payload)
    }
}
