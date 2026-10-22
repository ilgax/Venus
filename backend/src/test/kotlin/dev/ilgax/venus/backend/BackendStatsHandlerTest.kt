package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.StatGetPacket
import dev.ilgax.venus.protocol.StatSubscribePacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.Test

class BackendStatsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private val subscriptions = mockk<BackendStatSubscriptionManager>(relaxed = true)
    private val handler = BackendStatsHandler(platform, subscriptions)

    @Test
    fun `subscribe forwards requested stats and interval`() {
        val packet = StatSubscribePacket("stat_subscribe", 5, listOf("tps", "ram"))

        handler.handleSubscribe(player, packet)

        verify { subscriptions.subscribe(player.uuid, listOf("tps", "ram"), 5) }
    }

    @Test
    fun `get sends the requested stats snapshot`() {
        val packet = StatGetPacket("stat_get", listOf("uptime", "players"))
        every { platform.buildStatsJson(packet.stats) } returns "snapshot"

        handler.handleGet(player, packet)

        verify { platform.sendData(player, "snapshot") }
    }
}
