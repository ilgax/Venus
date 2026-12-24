package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerListPacketsTest {
    private val json = Json { explicitNulls = false }

    @Test
    fun `list packets round trip with their wire names`() {
        val get = ServerListGetPacket("server_list_get", "r", LIST_BANS, "ste", SORT_CREATED, false, 100)
        assertEquals(get, json.decodeFromString(json.encodeToString(ServerListGetPacket.serializer(), get)))

        val list =
            ServerListPacket(
                "server_list",
                "r",
                LIST_IP_BANS,
                listOf(ServerListEntry("", "203.0.113.5", reason = "spam", created = 1, expires = 2)),
                total = 1,
                revision = "1-2-false",
                viewerListed = true,
                viewerIp = "203.0.113.9",
                defaultOpLevel = 3,
            )
        val encoded = json.encodeToString(ServerListPacket.serializer(), list)
        assertTrue("\"viewer_listed\":true" in encoded)
        assertTrue("\"default_op_level\":3" in encoded)
        assertEquals(list, json.decodeFromString<ServerListPacket>(encoded))

        val ban = IpBanPacket("ip_ban", "r", "203.0.113.5", true, "spam", 60)
        assertTrue("\"duration_minutes\":60" in json.encodeToString(IpBanPacket.serializer(), ban))
        val toggle = WhitelistSetPacket("whitelist_set", "r", true)
        assertEquals(toggle, json.decodeFromString(json.encodeToString(WhitelistSetPacket.serializer(), toggle)))
    }

    @Test
    fun `hostile fields are refused`() {
        assertTrue(runCatching { ServerListGetPacket("server_list_get", "r", "admins") }.isFailure)
        assertTrue(runCatching { ServerListGetPacket("server_list_get", "r", LIST_BANS, sort = "uuid") }.isFailure)
        assertTrue(runCatching { ServerListGetPacket("server_list_get", "r", LIST_BANS, offset = -1) }.isFailure)
        assertTrue(runCatching { ServerListGetPacket("server_list_get", "r", LIST_BANS, "x".repeat(65)) }.isFailure)
        assertTrue(runCatching { IpBanPacket("ip_ban", "r", "1".repeat(46), true) }.isFailure)
        assertTrue(runCatching { IpBanPacket("ip_ban", "r", "1.2.3.4", true, durationMinutes = 0) }.isFailure)
        assertTrue(runCatching { PlayerAddPacket("player_add", "r", "Steve", "ban", durationMinutes = Long.MAX_VALUE) }.isFailure)
    }

    @Test
    fun `only dotted IPv4 addresses pass`() {
        listOf("1.2.3.4", "255.255.255.255", "0.0.0.0").forEach { assertTrue(isIpv4(it), it) }
        listOf("256.1.1.1", "1.2.3", "01.2.3.4", "::1", "example.com", "1.2.3.4 ", "1.2.3.4\nop me").forEach {
            assertFalse(isIpv4(it), it)
        }
    }
}
