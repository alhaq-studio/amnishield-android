package com.alhaq.amnishield.data.sync

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SupabaseRestAuthTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private var lastRequestPath: String = ""
    private var lastApiKeyHeader: String? = null
    private var lastRequestBody: String = ""
    private val requestBodies = mutableListOf<String>()
    private var nextResponseCode: Int = 200
    private var nextResponseBody: String = "{}"
    private var dynamicHandler: ((String) -> Pair<Int, String>)? = null

    @Before
    fun setUp() {
        requestBodies.clear()
        dynamicHandler = null
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            lastRequestPath = exchange.requestURI.path + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            lastApiKeyHeader = exchange.requestHeaders.getFirst("apikey")
            lastRequestBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            requestBodies.add(lastRequestBody)
            val (code, bodyText) = dynamicHandler?.invoke(lastRequestBody)
                ?: (nextResponseCode to nextResponseBody)
            val bytes = bodyText.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `ANON_KEY falls back to canonical non-empty JWT when env is missing`() {
        assertTrue("ANON_KEY must not be blank", SupabaseRest.ANON_KEY.isNotBlank())
        assertTrue(
            "ANON_KEY must be a JWT when .env is absent",
            SupabaseRest.ANON_KEY.startsWith("eyJ")
        )
        assertTrue(
            "BASE_URL must default to AmniShield Supabase project",
            SupabaseRest.BASE_URL.startsWith("https://")
        )
    }

    @Test
    fun `signUp sends canonical apikey header, normalizes email, and returns session when issued`() {
        nextResponseCode = 200
        nextResponseBody = """
            {
              "access_token": "tok_123",
              "refresh_token": "ref_456",
              "expires_in": 3600,
              "user": { "id": "usr_1", "email": "user@example.com" }
            }
        """.trimIndent()

        val rest = SupabaseRest(baseUrl = baseUrl)
        val session = rest.signUp("  User@Example.COM ", "secret123")

        assertNotNull(session)
        assertEquals("tok_123", session!!.accessToken)
        assertEquals("usr_1", session.userId)
        assertEquals("/auth/v1/signup", lastRequestPath)
        assertEquals(SupabaseRest.ANON_KEY, lastApiKeyHeader)
        assertTrue(lastRequestBody.contains(""""email":"user@example.com""""))
    }

    @Test
    fun `signUp throws 409 when GoTrue returns empty identities array for duplicate account`() {
        nextResponseCode = 200
        nextResponseBody = """{"id":"usr_existing","email":"user@example.com","identities":[]}"""

        val rest = SupabaseRest(baseUrl = baseUrl)
        try {
            rest.signUp("user@example.com", "secret123")
            fail("Expected AuthHttpException(409) for duplicate signup")
        } catch (e: SupabaseRest.AuthHttpException) {
            assertEquals(409, e.code)
        }
    }

    @Test
    fun `signUp returns null when email confirmation is pending with non-empty identities`() {
        nextResponseCode = 200
        nextResponseBody = """{"id":"usr_new","email":"user@example.com","identities":[{"id":"id_1"}]}"""

        val rest = SupabaseRest(baseUrl = baseUrl)
        val session = rest.signUp("user@example.com", "secret123")
        assertNull(session)
    }

    @Test
    fun `sendEmailOtp and verifyOtp include apikey header and verify session`() {
        nextResponseCode = 200
        nextResponseBody = "{}"

        val rest = SupabaseRest(baseUrl = baseUrl)
        rest.sendEmailOtp("  Test@Example.COM ")
        assertEquals("/auth/v1/otp", lastRequestPath)
        assertEquals(SupabaseRest.ANON_KEY, lastApiKeyHeader)
        assertTrue(lastRequestBody.contains(""""email":"test@example.com""""))

        nextResponseBody = """
            {
              "access_token": "otp_tok",
              "refresh_token": "otp_ref",
              "expires_in": 3600,
              "user": { "id": "usr_otp", "email": "test@example.com" }
            }
        """.trimIndent()
        val session = rest.verifyOtp("Test@Example.COM", "123 456", "email")
        assertEquals("/auth/v1/verify", lastRequestPath)
        assertEquals("otp_tok", session.accessToken)
        assertTrue(lastRequestBody.contains(""""token":"123456""""))
    }

    @Test
    fun `verifyOtp signup falls back to email OTP type when resend switched to sendEmailOtp`() {
        val sessionJson = """
            {
              "access_token": "email_fallback_tok",
              "refresh_token": "email_fallback_ref",
              "expires_in": 3600,
              "user": { "id": "usr_fb", "email": "test@example.com" }
            }
        """.trimIndent()
        dynamicHandler = { body ->
            if (body.contains(""""type":"signup"""")) {
                403 to """{"msg":"Token has expired or is invalid"}"""
            } else if (body.contains(""""type":"email"""")) {
                200 to sessionJson
            } else {
                400 to """{"msg":"unexpected type"}"""
            }
        }

        val rest = SupabaseRest(baseUrl = baseUrl)
        val session = rest.verifyOtp("test@example.com", "654321", "signup")
        assertEquals("email_fallback_tok", session.accessToken)
        assertEquals(2, requestBodies.size)
        assertTrue(requestBodies[0].contains(""""type":"signup""""))
        assertTrue(requestBodies[1].contains(""""type":"email""""))
    }

    @Test
    fun `verifyOtp does not retry fallback types on network IOException`() {
        val closedPort = server.address.port
        server.stop(0)

        val rest = SupabaseRest(baseUrl = "http://127.0.0.1:$closedPort")
        try {
            rest.verifyOtp("test@example.com", "123456", "email")
            fail("Expected IOException when server is unreachable")
        } catch (e: IOException) {
            assertTrue(e !is SupabaseRest.AuthHttpException)
        }
    }

    @Test
    fun `postAuth handles non-primitive error JSON object without crashing`() {
        nextResponseCode = 400
        nextResponseBody = """{"error":{"detail":"bad request"}}"""

        val rest = SupabaseRest(baseUrl = baseUrl)
        try {
            rest.signIn("test@example.com", "secret123")
            fail("Expected AuthHttpException")
        } catch (e: SupabaseRest.AuthHttpException) {
            assertEquals(400, e.code)
            assertEquals("Request failed (400)", e.message)
        }
    }
}
