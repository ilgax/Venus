package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.IpBanPacket
import dev.ilgax.venus.protocol.LIST_BANS
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.MAX_LIST_PAGE_ENTRIES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.PlayerActionResultPacket
import dev.ilgax.venus.protocol.PlayerAddPacket
import dev.ilgax.venus.protocol.SORT_EXPIRES
import dev.ilgax.venus.protocol.SORT_LEVEL
import dev.ilgax.venus.protocol.ServerListEntry
import dev.ilgax.venus.protocol.ServerListGetPacket
import dev.ilgax.venus.protocol.ServerListPacket
import dev.ilgax.venus.protocol.WhitelistSetPacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BackendServerListsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val admin = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = ArrayDeque<String>()
    private val lists = FakeLists()
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private var now = 1_000_000L

    init {
        every { platform.serverLists() } returns lists
        every { platform.sendData(admin, any()) } answers { sent.addLast(secondArg()) }
    }

    private val handler = BackendServerListsHandler(platform, json, clock = { now })

    private class FakeLists : BackendServerLists {
        val data = HashMap<String, List<ServerListEntry>>()
        var on = false
        val bans = mutableListOf<Triple<String, String, Long?>>()
        val pardons = mutableListOf<String>()

        override fun entries(list: String) = data[list].orEmpty()

        override fun whitelistOn() = on

        override fun setWhitelistOn(enabled: Boolean): BackendActionOutcome {
            on = enabled
            return BackendActionOutcome(true, "ok")
        }

        override fun banIp(
            ip: String,
            reason: String,
            expiresAt: Long?,
        ): BackendActionOutcome {
            bans += Triple(ip, reason, expiresAt)
            return BackendActionOutcome(true, "ok")
        }

        override fun pardonIp(ip: String): BackendActionOutcome {
            pardons += ip
            return BackendActionOutcome(true, "ok")
        }
    }

    private fun player(
        name: String,
        level: Int? = null,
        expires: Long? = null,
        reason: String? = null,
        uuid: String = UUID.randomUUID().toString(),
    ) = ServerListEntry(uuid, name, level = level, expires = expires, reason = reason)

    private fun get(
        list: String,
        query: String? = null,
        sort: String = "name",
        ascending: Boolean = true,
        offset: Int = 0,
    ): ServerListPacket {
        handler.handleGet(admin, ServerListGetPacket("server_list_get", "r", list, query, sort, ascending, offset))
        return json.decodeFromString(sent.removeFirst())
    }

    private fun result(): PlayerActionResultPacket = json.decodeFromString(sent.removeFirst())

    @Test
    fun `a list is searched, sorted and marks the asking player`() {
        lists.data[LIST_OPERATORS] =
            listOf(player("bob", level = 4), player("Alice", level = 2), player("Admin", level = 3, uuid = admin.uuid.toString()))
        lists.data[LIST_WHITELIST] = listOf(player("Admin", uuid = admin.uuid.toString()))

        val byName = get(LIST_OPERATORS)
        assertEquals(listOf("Admin", "Alice", "bob"), byName.entries.map { it.name })
        assertEquals(listOf(true, false, false), byName.entries.map { it.self })
        assertTrue(byName.viewerListed)
        assertEquals("Admin", byName.viewerName)

        assertEquals(listOf("bob", "Admin", "Alice"), get(LIST_OPERATORS, sort = SORT_LEVEL, ascending = false).entries.map { it.name })

        val found = get(LIST_OPERATORS, query = "ali")
        assertEquals(1, found.total)
        assertEquals(listOf("Alice"), found.entries.map { it.name })
    }

    @Test
    fun `expired bans are left out, permanent ones end last and reasons are searched`() {
        lists.data[LIST_BANS] =
            listOf(player("forever"), player("soon", expires = now + 10, reason = "spam"), player("gone", expires = now - 1))

        val page = get(LIST_BANS, sort = SORT_EXPIRES)

        assertEquals(listOf("soon", "forever"), page.entries.map { it.name })
        assertEquals(listOf("soon"), get(LIST_BANS, query = "spam").entries.map { it.name })
    }

    @Test
    fun `long lists page and each page fits a packet`() {
        lists.data[LIST_BANS] = (1..500).map { player("p%03d".format(it), reason = "é".repeat(256)) }

        var offset = 0
        val names = mutableListOf<String>()
        while (offset < 500) {
            handler.handleGet(admin, ServerListGetPacket("server_list_get", "r", LIST_BANS, offset = offset))
            val raw = sent.removeFirst()
            assertTrue(raw.toByteArray().size <= MAX_PACKET_SIZE)
            val page = json.decodeFromString<ServerListPacket>(raw)
            assertEquals(500, page.total)
            assertTrue(page.entries.size in 1..MAX_LIST_PAGE_ENTRIES)
            names += page.entries.map { it.name }
            offset += page.entries.size
        }
        assertEquals((1..500).map { "p%03d".format(it) }, names)
    }

    @Test
    fun `the revision changes with the list and the switch but not with its order`() {
        val a = player("a")
        val b = player("b")
        lists.data[LIST_WHITELIST] = listOf(a, b)
        val first = get(LIST_WHITELIST).revision
        lists.data[LIST_WHITELIST] = listOf(b, a)
        assertEquals(first, get(LIST_WHITELIST).revision)
        lists.on = true
        assertNotEquals(first, get(LIST_WHITELIST).revision)
        lists.on = false
        lists.data[LIST_WHITELIST] = listOf(a)
        assertNotEquals(first, get(LIST_WHITELIST).revision)
    }

    @Test
    fun `reads are rate limited`() {
        repeat(60) { get(LIST_BANS) }

        handler.handleGet(admin, ServerListGetPacket("server_list_get", "r", LIST_BANS))

        assertTrue(sent.removeFirst().contains("rate_limited"))
        now += 10_000
        assertEquals(0, get(LIST_BANS).total)
    }

    @Test
    fun `the whitelist switch answers with a result`() {
        handler.handleWhitelistSet(admin, WhitelistSetPacket("whitelist_set", "w", true))

        assertTrue(lists.on)
        val result = result()
        assertEquals("w", result.requestId)
        assertTrue(result.success)
    }

    @Test
    fun `ip bans take only IPv4 and clean the reason`() {
        handler.handleIpBan(admin, IpBanPacket("ip_ban", "1", "example.com", true))
        assertFalse(result().success)
        assertTrue(lists.bans.isEmpty())

        handler.handleIpBan(admin, IpBanPacket("ip_ban", "2", " 203.0.113.5 ", true, "bad\n\u00A7cbot", 60))
        assertTrue(result().success)
        assertEquals(Triple("203.0.113.5", "badcbot", now + 3_600_000L), lists.bans.single())

        handler.handleIpBan(admin, IpBanPacket("ip_ban", "3", "203.0.113.6", true))
        assertEquals(Triple("203.0.113.6", BackendBanRequest.DEFAULT_REASON, null), lists.bans.last())
    }

    @Test
    fun `only a listed address can be pardoned`() {
        lists.data[LIST_IP_BANS] = listOf(ServerListEntry("", "2001:db8::1"))

        handler.handleIpBan(admin, IpBanPacket("ip_ban", "1", "203.0.113.5", false))
        assertFalse(result().success)
        handler.handleIpBan(admin, IpBanPacket("ip_ban", "2", "2001:db8::1", false))
        assertTrue(result().success)
        assertEquals(listOf("2001:db8::1"), lists.pardons)
    }

    @Test
    fun `adding by name refuses anything that is not a name`() {
        val players = mockk<BackendPlayers>(relaxed = true)
        every { platform.players() } returns players
        val adds = BackendPlayersHandler(platform, json, lookups = { it.run() })

        adds.handleAdd(admin, PlayerAddPacket("player_add", "a", "x\nop Eve", "whitelist"))
        assertFalse(result().success)
        adds.handleAdd(admin, PlayerAddPacket("player_add", "b", "@a", "operator"))
        assertFalse(result().success)

        verify(exactly = 0) { players.lookupProfile(any()) }
    }

    @Test
    fun `the activity log names whitelist and ip changes`() {
        val summaries = BackendActivitySummaries(platform)

        fun text(
            type: String,
            packet: Any,
        ) = summaries.summarize(admin, type, packet)?.text

        assertEquals("turned the whitelist on", text("whitelist_set", WhitelistSetPacket("whitelist_set", "r", true)))
        assertEquals("banned IP 1.2.3.4 (bot, 60 minutes)", text("ip_ban", IpBanPacket("ip_ban", "r", "1.2.3.4", true, "bot", 60)))
        assertEquals("unbanned IP 1.2.3.4", text("ip_ban", IpBanPacket("ip_ban", "r", "1.2.3.4", false)))
        assertEquals("banned Steve (spam)", text("player_add", PlayerAddPacket("player_add", "r", "Steve", "ban", "spam")))
        assertEquals("made Steve an operator", text("player_add", PlayerAddPacket("player_add", "r", "Steve", "operator")))
        assertEquals(null, text("server_list_get", ServerListGetPacket("server_list_get", "r", LIST_BANS)))
    }
}
