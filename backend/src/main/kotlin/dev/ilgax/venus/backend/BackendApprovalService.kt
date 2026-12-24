package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.KeyInfoStore
import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ACTIVITY_ACCESS
import dev.ilgax.venus.protocol.AccessRequestEntry
import dev.ilgax.venus.protocol.MAX_ACCESS_FINGERPRINT_LENGTH
import dev.ilgax.venus.protocol.MAX_ACCESS_NAME_LENGTH
import java.util.UUID

data class BackendApprovalResult(
    val success: Boolean,
    val message: String,
)

class BackendApprovalService(
    private val platform: BackendPlatform,
    private val authHandler: BackendAuthHandler,
    private val sessionManager: SessionManager,
    private val cleanupActiveSession: (java.util.UUID) -> Unit = {},
    private val activityLog: BackendActivityLog? = null,
    private val keyInfo: KeyInfoStore? = null,
) {
    fun allowNextPending(): BackendApprovalResult {
        while (true) {
            val entry =
                sessionManager.getNextPendingApproval()
                    ?: return BackendApprovalResult(success = false, message = "No pending Venus requests.")

            val (uuid, approval) = entry
            val player = platform.player(uuid)
            if (player == null) {
                sessionManager.removePendingApproval(uuid)
                authHandler.cancelPendingApproval(uuid)
                continue
            }

            val fingerprint = Handshake.fingerprint(approval.clientPublicKey)
            if (!AuthorizedKeys.tryAuthorize(approval.clientPublicKeyBase64, player.name, platform.config.maxUsers)) {
                sessionManager.removePendingApproval(uuid)
                authHandler.cancelPendingApproval(uuid)
                authHandler.notifyMaxUsers(player)
                platform.logger.warning(
                    "${player.name} could not be authorized because max_users (${platform.config.maxUsers}) was reached.",
                )
                return BackendApprovalResult(
                    success = false,
                    message = "Cannot authorize ${player.name}: max_users (${platform.config.maxUsers}) reached.",
                )
            }
            sessionManager.removePendingApproval(uuid)
            authHandler.cancelPendingApproval(uuid)
            keyInfo?.approved(fingerprint, CONSOLE_ACTOR)
            authHandler.startApprovedChallenge(player, approval.clientPublicKey)
            platform.logger.info("${player.name} (key $fingerprint) authorized via console.")
            activityLog?.record(CONSOLE_ACTOR, null, null, ACTIVITY_ACCESS, "approved ${player.name} (key ${shortKey(fingerprint)})")
            return BackendApprovalResult(success = true, message = "${player.name} (key $fingerprint) authorized.")
        }
    }

    fun denyNextPending(): BackendApprovalResult {
        while (true) {
            val entry =
                sessionManager.getNextPendingApproval()
                    ?: return BackendApprovalResult(success = false, message = "No pending Venus requests.")

            val (uuid, approval) = entry
            val player = platform.player(uuid)
            sessionManager.removePendingApproval(uuid)
            authHandler.cancelPendingApproval(uuid)
            if (player == null) {
                continue
            }
            authHandler.notifyDenied(player)
            val fingerprint = Handshake.fingerprint(approval.clientPublicKey)
            activityLog?.record(CONSOLE_ACTOR, null, null, ACTIVITY_ACCESS, "denied ${player.name} (key ${shortKey(fingerprint)})")
            return BackendApprovalResult(success = true, message = "${player.name} (key $fingerprint) denied.")
        }
    }

    /** The waiting requests whose player is still online, oldest first. */
    fun pending(): List<AccessRequestEntry> =
        sessionManager.pendingApprovalsInOrder().mapNotNull { (uuid, approval) ->
            val player = platform.player(uuid) ?: return@mapNotNull null
            AccessRequestEntry(
                uuid.toString(),
                player.name.take(MAX_ACCESS_NAME_LENGTH),
                Handshake.fingerprint(approval.clientPublicKey).take(MAX_ACCESS_FINGERPRINT_LENGTH),
                approval.requestedAt,
            )
        }

    /** Lets the client of request [id] in, or turns it away; [actor] is the Venus user who decided. */
    fun decide(
        id: String,
        allow: Boolean,
        actor: BackendPlayer,
    ): BackendApprovalResult {
        val uuid = runCatching { UUID.fromString(id) }.getOrNull() ?: return gone()
        val approval = sessionManager.removePendingApproval(uuid) ?: return gone()
        authHandler.cancelPendingApproval(uuid)
        val player = platform.player(uuid) ?: return gone()
        val fingerprint = Handshake.fingerprint(approval.clientPublicKey)
        if (!allow) {
            authHandler.notifyDenied(player)
            platform.logger.info("${player.name} (key $fingerprint) denied by ${actor.name}.")
            activityLog?.record(actor, ACTIVITY_ACCESS, "denied ${player.name} (key ${shortKey(fingerprint)})")
            return BackendApprovalResult(success = true, message = "${player.name} was turned away.")
        }
        if (!AuthorizedKeys.tryAuthorize(approval.clientPublicKeyBase64, player.name, platform.config.maxUsers)) {
            authHandler.notifyMaxUsers(player)
            return BackendApprovalResult(
                success = false,
                message =
                    "Can't let ${player.name} in: the server keeps at most ${platform.config.maxUsers} Venus keys (max_users). " +
                        "Revoke one to make room.",
            )
        }
        keyInfo?.approved(fingerprint, actor.name)
        authHandler.startApprovedChallenge(player, approval.clientPublicKey)
        platform.logger.info("${player.name} (key $fingerprint) authorized by ${actor.name}.")
        activityLog?.record(actor, ACTIVITY_ACCESS, "approved ${player.name} (key ${shortKey(fingerprint)})")
        return BackendApprovalResult(success = true, message = "${player.name} can use Venus now.")
    }

    private fun gone() =
        BackendApprovalResult(success = false, message = "That request is gone: it was answered, timed out or the player left.")

    fun listAuthorized(): List<String> {
        val entries = AuthorizedKeys.list()
        if (entries.isEmpty()) return listOf("No authorized Venus keys.")
        return listOf("Authorized Venus keys (${entries.size}):") +
            entries.map { entry ->
                val claimed = if (entry.comment.isEmpty()) "(no claimed name)" else "(claimed: ${entry.comment})"
                "  ${entry.fingerprint}  $claimed"
            }
    }

    /**
     * Revokes a key for the Venus user [actor], as [revoke] does for the console. The last key stays:
     * without it nobody could use the panel, so only the console may take it.
     */
    fun revokeFromPanel(
        fingerprint: String,
        actor: BackendPlayer,
    ): BackendApprovalResult =
        synchronized(AuthorizedKeys) {
            val entries = AuthorizedKeys.list()
            when {
                entries.none { it.fingerprint == fingerprint } ->
                    BackendApprovalResult(success = false, message = "That key is no longer approved.")
                entries.size <= 1 ->
                    BackendApprovalResult(success = false, message = "The last key can only be revoked from the server console.")
                else -> revoke(fingerprint, actor.name, actor)
            }
        }

    fun revoke(
        fingerprint: String,
        actor: String,
        player: BackendPlayer? = null,
    ): BackendApprovalResult {
        if (!fingerprint.startsWith("SHA256:")) {
            return BackendApprovalResult(
                success = false,
                message =
                    "Revocation by name is not supported (names are spoofable in offline mode). " +
                        "Run 'venus list' to see key fingerprints.",
            )
        }
        val removed =
            AuthorizedKeys.removeEntryByFingerprint(fingerprint)
                ?: return BackendApprovalResult(success = false, message = "No authorized Venus key found for $fingerprint.")
        keyInfo?.forget(fingerprint)
        // Logged before the sessions end, or revoking your own key would lose which key you signed in with.
        val summary = "revoked key ${shortKey(fingerprint)}"
        if (player == null) {
            activityLog?.record(actor, null, null, ACTIVITY_ACCESS, summary)
        } else {
            activityLog?.record(player, ACTIVITY_ACCESS, summary)
        }
        val deactivated = deactivateSessionsForKey(removed.publicKeyBase64)
        platform.logger.info("Venus key revoked by $actor: $fingerprint; deactivated $deactivated active session(s)")
        return BackendApprovalResult(success = true, message = "Revoked Venus key $fingerprint.")
    }

    fun deactivateSessionsForKey(publicKeyBase64: String): Int {
        val publicKey =
            try {
                Handshake.decodePublicKey(publicKeyBase64)
            } catch (_: Exception) {
                return 0
            }
        val revoked = sessionManager.revokeByPublicKey(publicKey)
        revoked.affected.forEach(authHandler::cancelPendingAuth)
        revoked.active.forEach(cleanupActiveSession)
        // Without this the client still thinks it's connected and every request goes unanswered.
        revoked.affected.forEach { uuid -> platform.player(uuid)?.let(authHandler::notifyRevoked) }
        return revoked.active.size
    }

    private fun shortKey(fingerprint: String) = BackendActivityLog.shortFingerprint(fingerprint)

    private companion object {
        const val CONSOLE_ACTOR = "console"
    }
}
