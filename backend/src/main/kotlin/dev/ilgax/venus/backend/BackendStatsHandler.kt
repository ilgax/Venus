package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.StatGetPacket
import dev.ilgax.venus.protocol.StatSubscribePacket

class BackendStatsHandler(
    private val platform: BackendPlatform,
    private val subscriptions: BackendStatSubscriptionManager,
) {
    fun handleSubscribe(
        player: BackendPlayer,
        packet: StatSubscribePacket,
    ) {
        subscriptions.subscribe(player.uuid, packet.stats, packet.intervalSeconds)
    }

    fun handleGet(
        player: BackendPlayer,
        packet: StatGetPacket,
    ) {
        platform.sendData(player, platform.buildStatsJson(packet.stats))
    }
}
