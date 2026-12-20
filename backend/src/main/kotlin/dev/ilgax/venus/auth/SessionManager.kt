package dev.ilgax.venus.auth

import dev.ilgax.venus.protocol.PeerProtocol
import java.security.PublicKey
import java.util.AbstractMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

data class PendingSession(
    val clientPublicKey: PublicKey,
    val challenge: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingSession) return false
        return clientPublicKey == other.clientPublicKey &&
            challenge.contentEquals(other.challenge)
    }

    override fun hashCode(): Int {
        var result = clientPublicKey.hashCode()
        result = 31 * result + challenge.contentHashCode()
        return result
    }
}

data class PendingApproval(
    val clientPublicKey: PublicKey,
    val clientPublicKeyBase64: String,
    val requestId: String = UUID.randomUUID().toString(),
    /** Epoch milliseconds. */
    val requestedAt: Long = System.currentTimeMillis(),
)

data class RevokedSessions(
    val active: Set<UUID>,
    val pendingChallenges: Set<UUID>,
    val pendingApprovals: Set<UUID>,
) {
    val affected: Set<UUID>
        get() = active + pendingChallenges + pendingApprovals
}

class SessionManager {
    private val pendingSessions = ConcurrentHashMap<UUID, PendingSession>()
    private val pendingApprovals = ConcurrentHashMap<UUID, PendingApproval>()
    private val pendingApprovalOrder = ConcurrentLinkedQueue<UUID>()
    private val activeSessions = ConcurrentHashMap<UUID, PublicKey>()
    private val peerProtocols = ConcurrentHashMap<UUID, PeerProtocol>()

    /** Remembers what the player's client announced in its key packet. */
    fun setPeerProtocol(
        uuid: UUID,
        protocol: PeerProtocol,
    ) {
        peerProtocols[uuid] = protocol
    }

    /** What the player's client announced; [PeerProtocol.LEGACY] when it announced nothing. */
    fun peerProtocol(uuid: UUID): PeerProtocol = peerProtocols[uuid] ?: PeerProtocol.LEGACY

    fun forgetPeer(uuid: UUID) {
        peerProtocols.remove(uuid)
    }

    fun addPending(
        uuid: UUID,
        session: PendingSession,
    ) {
        pendingSessions[uuid] = session
    }

    fun getPending(uuid: UUID): PendingSession? = pendingSessions[uuid]

    fun removePending(uuid: UUID) = pendingSessions.remove(uuid)

    fun addPendingApproval(
        uuid: UUID,
        approval: PendingApproval,
    ) {
        // A player who asks again keeps their place; one whose earlier request was dropped joins at the back
        // instead of reusing the stale spot it left in the queue.
        if (pendingApprovals.put(uuid, approval) == null) {
            pendingApprovalOrder.remove(uuid)
            pendingApprovalOrder.add(uuid)
        }
    }

    fun getPendingApproval(uuid: UUID): PendingApproval? = pendingApprovals[uuid]

    fun removePendingApproval(uuid: UUID) = pendingApprovals.remove(uuid)

    /** The waiting approvals, oldest first. */
    fun pendingApprovalsInOrder(): List<Pair<UUID, PendingApproval>> =
        pendingApprovalOrder.distinct().mapNotNull { uuid -> pendingApprovals[uuid]?.let { uuid to it } }

    /** The players with a live Venus session. */
    fun activeIds(): Set<UUID> = activeSessions.keys.toSet()

    fun getNextPendingApproval(): Map.Entry<UUID, PendingApproval>? {
        while (true) {
            val uuid = pendingApprovalOrder.poll() ?: return null
            val approval = pendingApprovals.remove(uuid)
            if (approval != null) {
                return AbstractMap.SimpleEntry(uuid, approval)
            }
        }
    }

    fun activate(
        uuid: UUID,
        publicKey: PublicKey,
    ) {
        activeSessions[uuid] = publicKey
    }

    fun activatePending(
        uuid: UUID,
        pending: PendingSession,
    ): Boolean {
        if (!pendingSessions.remove(uuid, pending)) return false
        activeSessions[uuid] = pending.clientPublicKey
        return true
    }

    fun isActive(uuid: UUID) = activeSessions.containsKey(uuid)

    /** The key the player's active session signed in with. */
    fun publicKey(uuid: UUID): PublicKey? = activeSessions[uuid]

    fun revokeByPublicKey(publicKey: PublicKey): RevokedSessions =
        RevokedSessions(
            active = activeSessions.removeMatching { it == publicKey },
            pendingChallenges = pendingSessions.removeMatching { it.clientPublicKey == publicKey },
            pendingApprovals = pendingApprovals.removeMatching { it.clientPublicKey == publicKey },
        )

    fun deactivate(uuid: UUID) {
        activeSessions.remove(uuid)
        pendingSessions.remove(uuid)
        pendingApprovals.remove(uuid)
    }

    fun clearAll() {
        peerProtocols.clear()
        pendingSessions.clear()
        pendingApprovals.clear()
        pendingApprovalOrder.clear()
        activeSessions.clear()
    }

    private fun <T> ConcurrentHashMap<UUID, T>.removeMatching(predicate: (T) -> Boolean): Set<UUID> =
        entries
            .mapNotNull { (uuid, value) ->
                uuid.takeIf { predicate(value) && remove(uuid, value) }
            }.toSet()
}
