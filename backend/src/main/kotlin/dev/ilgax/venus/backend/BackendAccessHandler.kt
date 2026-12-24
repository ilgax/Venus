package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.AccessDecisionPacket
import dev.ilgax.venus.protocol.AccessRequestsGetPacket
import dev.ilgax.venus.protocol.AccessRequestsPacket
import dev.ilgax.venus.protocol.AccessResultPacket
import dev.ilgax.venus.protocol.MAX_ACCESS_REQUESTS
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.VenusProtocol
import kotlinx.serialization.json.Json

/**
 * The Access page: lists the clients waiting to be let in and approves or denies one, as `venus allow` and
 * `venus deny` do from the console. Every live session that speaks the Access protocol hears when the list
 * changes, so the sidebar can show that someone is waiting.
 */
class BackendAccessHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val approvals: BackendApprovalService,
) {
    fun handleGet(
        player: BackendPlayer,
        packet: AccessRequestsGetPacket,
    ) {
        platform.sendData(player, encodeList(packet.requestId))
    }

    fun handleDecide(
        player: BackendPlayer,
        packet: AccessDecisionPacket,
    ) {
        val result = approvals.decide(packet.id, packet.allow, player)
        val answer = AccessResultPacket("access_result", packet.requestId, result.success, result.message.take(MAX_ACTION_MESSAGE_LENGTH))
        platform.sendData(player, json.encodeToString(AccessResultPacket.serializer(), answer))
    }

    /** Sends the waiting requests to [player] unasked, when there are any. */
    fun sendCurrent(player: BackendPlayer) {
        if (approvals.pending().isNotEmpty()) platform.sendData(player, encodeList(""))
    }

    /** Sends the list to every live session that understands it. */
    fun broadcast() {
        val ids = sessionManager.activeIds().filter { sessionManager.peerProtocol(it).supports(VenusProtocol.ACCESS_REQUESTS) }
        if (ids.isEmpty()) return
        val data = encodeList("")
        ids.forEach { uuid -> platform.player(uuid)?.let { platform.sendData(it, data) } }
    }

    private fun encodeList(requestId: String): String =
        json.encodeToString(
            AccessRequestsPacket.serializer(),
            AccessRequestsPacket("access_requests", requestId, approvals.pending().take(MAX_ACCESS_REQUESTS)),
        )
}
