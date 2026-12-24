package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.KeyInfoStore
import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.AccessKeyEntry
import dev.ilgax.venus.protocol.AccessKeysGetPacket
import dev.ilgax.venus.protocol.AccessKeysPacket
import dev.ilgax.venus.protocol.AccessResultPacket
import dev.ilgax.venus.protocol.AccessRevokePacket
import dev.ilgax.venus.protocol.MAX_ACCESS_KEYS
import dev.ilgax.venus.protocol.MAX_ACCESS_NAME_LENGTH
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import kotlinx.serialization.json.Json

/** The Access page's approved keys: lists them and revokes one, as `venus list` and `venus revoke` do. */
class BackendAccessKeysHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val approvals: BackendApprovalService,
    private val keyInfo: KeyInfoStore,
) {
    fun handleGet(
        player: BackendPlayer,
        packet: AccessKeysGetPacket,
    ) {
        sendKeys(player, packet.requestId)
    }

    fun handleRevoke(
        player: BackendPlayer,
        packet: AccessRevokePacket,
    ) {
        val result = approvals.revokeFromPanel(packet.fingerprint, player)
        val answer = AccessResultPacket("access_result", packet.requestId, result.success, result.message.take(MAX_ACTION_MESSAGE_LENGTH))
        platform.sendData(player, json.encodeToString(AccessResultPacket.serializer(), answer))
        // Revoking your own key ended this session.
        if (sessionManager.isActive(player.uuid)) sendKeys(player, packet.requestId)
    }

    private fun sendKeys(
        player: BackendPlayer,
        requestId: String,
    ) {
        val own = fingerprintOf(player)
        val online =
            sessionManager
                .activeIds()
                .mapNotNull { sessionManager.publicKey(it) }
                .mapTo(mutableSetOf()) { Handshake.fingerprint(it) }
        val entries =
            AuthorizedKeys.list().map { key ->
                val info = keyInfo.get(key.fingerprint)
                AccessKeyEntry(
                    key.fingerprint,
                    key.comment.take(MAX_ACCESS_NAME_LENGTH),
                    info?.approvedAt,
                    info?.approvedBy?.take(MAX_ACCESS_NAME_LENGTH),
                    info?.lastUsed,
                    online = key.fingerprint in online,
                    you = key.fingerprint == own,
                )
            }
        // The asker's key and those in use first, so a cut list still has them.
        val shown =
            entries
                .sortedWith(
                    compareByDescending<AccessKeyEntry> { it.you }
                        .thenByDescending { it.online }
                        .thenByDescending { it.lastUsed ?: 0L },
                ).take(MAX_ACCESS_KEYS)
        platform.sendData(
            player,
            json.encodeToString(AccessKeysPacket.serializer(), AccessKeysPacket("access_keys", requestId, shown, entries.size)),
        )
    }

    private fun fingerprintOf(player: BackendPlayer): String? = sessionManager.publicKey(player.uuid)?.let(Handshake::fingerprint)
}
