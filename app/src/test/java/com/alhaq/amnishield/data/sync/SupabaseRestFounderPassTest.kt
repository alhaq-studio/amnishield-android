package com.alhaq.amnishield.data.sync

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SupabaseRestFounderPassTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var rest: SupabaseRest
    private lateinit var session: SupabaseRest.Session

    private var requestCount: Int = 0
    private var lastMethod: String = ""
    private var lastPath: String = ""
    private var lastBody: String = ""
    private var nextCode: Int = 200
    private var nextBody: String = "{}"

    @Before
    fun setUp() {
        requestCount = 0
        lastMethod = ""
        lastPath = ""
        lastBody = ""
        nextCode = 200
        nextBody = "{}"

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requestCount += 1
            lastMethod = exchange.requestMethod
            lastPath = exchange.requestURI.path + (exchange.requestURI.rawQuery?.let { "?$it" } ?: "")
            lastBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val bytes = nextBody.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(nextCode, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        rest = SupabaseRest(baseUrl = baseUrl, anonKey = "test-anon-key")
        session = SupabaseRest.Session(
            accessToken = "test-jwt",
            refreshToken = "test-refresh",
            userId = "11111111-1111-1111-1111-111111111111",
            email = "member@example.com"
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `isValidAccountUsername accepts valid handles and rejects invalid or reserved names`() {
        assertTrue(SupabaseRest.isValidAccountUsername("alice_01"))
        assertTrue(SupabaseRest.isValidAccountUsername("  Zayd_99 "))
        assertTrue(SupabaseRest.isValidAccountUsername("abc"))
        assertTrue(SupabaseRest.isValidAccountUsername("a".repeat(24)))

        assertFalse(SupabaseRest.isValidAccountUsername("ab"))
        assertFalse(SupabaseRest.isValidAccountUsername("a".repeat(25)))
        assertFalse(SupabaseRest.isValidAccountUsername("bad-name"))
        assertFalse(SupabaseRest.isValidAccountUsername("bad name"))
        assertFalse(SupabaseRest.isValidAccountUsername("admin"))
        assertFalse(SupabaseRest.isValidAccountUsername("AlHaq_Team"))
        assertFalse(SupabaseRest.isValidAccountUsername("habibur_rahman"))
        assertFalse(SupabaseRest.isValidAccountUsername("amnishield"))
        assertFalse(SupabaseRest.isValidAccountUsername("founder"))
    }

    @Test
    fun `updateProfileUsername rejects invalid format locally without network call`() {
        val result = rest.updateProfileUsername(session, "admin")
        assertTrue(result is SupabaseRest.UsernameUpdateResult.Error)
        assertEquals(0, requestCount)
    }

    @Test
    fun `updateProfileUsername sends normalized PATCH and returns Success`() {
        nextCode = 204
        nextBody = ""

        val result = rest.updateProfileUsername(session, "  Alice_42 ")

        assertEquals(SupabaseRest.UsernameUpdateResult.Success("alice_42"), result)
        assertEquals("PATCH", lastMethod)
        assertTrue(lastPath.startsWith("/rest/v1/profiles?id=eq."))
        assertTrue(lastBody.contains("\"username\":\"alice_42\""))
    }

    @Test
    fun `updateProfileUsername maps duplicate, clear-block, and format errors`() {
        nextCode = 409
        nextBody = """{"code":"23505","message":"duplicate key value"}"""
        val dup = rest.updateProfileUsername(session, "taken_user")
        assertTrue(dup is SupabaseRest.UsernameUpdateResult.Error)
        assertTrue((dup as SupabaseRest.UsernameUpdateResult.Error).message.contains("already taken"))

        nextCode = 400
        nextBody = """{"message":"Cannot clear account username while listed"}"""
        val clearErr = rest.updateProfileUsername(session, "alice_42")
        assertTrue(clearErr is SupabaseRest.UsernameUpdateResult.Error)
        assertTrue((clearErr as SupabaseRest.UsernameUpdateResult.Error).message.contains("Founders Wall"))

        nextCode = 400
        nextBody = """{"code":"23514","message":"profiles_username_format_check"}"""
        val fmtErr = rest.updateProfileUsername(session, "alice_42")
        assertTrue(fmtErr is SupabaseRest.UsernameUpdateResult.Error)
        assertTrue((fmtErr as SupabaseRest.UsernameUpdateResult.Error).message.contains("invalid or reserved"))
    }

    @Test
    fun `fetchFounderEntitlement parses eligible, empty, and malformed responses`() {
        nextCode = 200
        nextBody = """[{"is_eligible":true,"qualifying_plan":"monthly","paid_monthly_streak":3,"revoked_reason":null}]"""
        val ent = rest.fetchFounderEntitlement(session)
        assertNotNull(ent)
        assertTrue(ent!!.isEligible)
        assertEquals("monthly", ent.qualifyingPlan)
        assertEquals(3, ent.paidMonthlyStreak)
        assertNull(ent.revokedReason)

        nextBody = "[]"
        val empty = rest.fetchFounderEntitlement(session)
        assertNotNull(empty)
        assertFalse(empty!!.isEligible)

        nextBody = "not-json"
        assertNull(rest.fetchFounderEntitlement(session))
    }

    @Test
    fun `claimFounderSupporterSlot parses success handle and server error message`() {
        nextCode = 200
        nextBody = """{"handle":"alice_42"}"""
        val ok = rest.claimFounderSupporterSlot(session)
        assertTrue(ok.isSuccess)
        assertEquals("alice_42", ok.getOrNull())
        assertEquals("POST", lastMethod)
        assertEquals("/rest/v1/rpc/claim_founder_supporter_slot", lastPath)

        nextCode = 400
        nextBody = """{"message":"All 10 Founding Supporter slots have been claimed."}"""
        val err = rest.claimFounderSupporterSlot(session)
        assertTrue(err.isFailure)
        assertEquals("All 10 Founding Supporter slots have been claimed.", err.exceptionOrNull()?.message)
    }

    @Test
    fun `setFounderWallVisibility sends p_visible payload and handles failure`() {
        nextCode = 204
        nextBody = ""
        val ok = rest.setFounderWallVisibility(session, false)
        assertTrue(ok.isSuccess)
        assertEquals("/rest/v1/rpc/set_founder_wall_visibility", lastPath)
        assertTrue(lastBody.contains("\"p_visible\":false"))

        nextCode = 500
        nextBody = "{}"
        assertTrue(rest.setFounderWallVisibility(session, true).isFailure)
    }
}
