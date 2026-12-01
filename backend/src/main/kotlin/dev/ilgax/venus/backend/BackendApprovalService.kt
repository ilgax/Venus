package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ACTIVITY_ACCESS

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

    fun listAuthorized(): List<String> {
        val entries = AuthorizedKeys.list()
        if (entries.isEmpty()) return listOf("No authorized Venus keys.")
        return listOf("Authorized Venus keys (${entries.size}):") +
            entries.map { entry ->
                val claimed = if (entry.comment.isEmpty()) "(no claimed name)" else "(claimed: ${entry.comment})"
                "  ${entry.fingerprint}  $claimed"
            }
    }

    fun revoke(
        fingerprint: String,
        actor: String,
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
        val deactivated = deactivateSessionsForKey(removed.publicKeyBase64)
        platform.logger.info("Venus key revoked by $actor: $fingerprint; deactivated $deactivated active session(s)")
        activityLog?.record(actor, null, null, ACTIVITY_ACCESS, "revoked key ${shortKey(fingerprint)}")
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
