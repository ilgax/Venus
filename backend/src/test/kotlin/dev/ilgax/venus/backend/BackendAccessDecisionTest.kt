package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.PendingApproval
import dev.ilgax.venus.auth.SessionManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackendAccessDecisionTest {
    private lateinit var platform: BackendPlatform
    private lateinit var authHandler: BackendAuthHandler
    private val sessionManager = SessionManager()
    private lateinit var approvals: BackendApprovalService
    private val admin = BackendPlayer(UUID.randomUUID(), "Admin")

    @Before
    fun setup() {
        platform = mockk(relaxed = true)
        authHandler = mockk(relaxed = true)
        approvals = BackendApprovalService(platform, authHandler, sessionManager)
        mockkObject(AuthorizedKeys)
        every { platform.config } returns BackendConfig(maxUsers = 10, authTimeoutSeconds = 60)
    }

    @After
    fun teardown() {
        unmockkAll()
    }

    private fun waiting(name: String): Pair<BackendPlayer, PendingApproval> {
        val player = BackendPlayer(UUID.randomUUID(), name)
        val key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public
        val approval = PendingApproval(key, Base64.getEncoder().encodeToString(key.encoded), requestedAt = 1_000)
        sessionManager.addPendingApproval(player.uuid, approval)
        every { platform.player(player.uuid) } returns player
        return player to approval
    }

    @Test
    fun `pending lists the online requests oldest first`() {
        val (steve, _) = waiting("Steve")
        val (alex, _) = waiting("Alex")
        assertEquals(listOf(steve.uuid.toString(), alex.uuid.toString()), approvals.pending().map { it.id })
        assertEquals("Steve", approvals.pending().first().playerName)
        assertTrue(
            approvals
                .pending()
                .first()
                .fingerprint
                .startsWith("SHA256:"),
        )
    }

    @Test
    fun `approving one request lets that player in and leaves the rest`() {
        val (steve, approval) = waiting("Steve")
        val (alex, _) = waiting("Alex")
        every { AuthorizedKeys.tryAuthorize(any(), any(), any()) } returns true

        val result = approvals.decide(steve.uuid.toString(), allow = true, actor = admin)

        assertTrue(result.success)
        verify { authHandler.startApprovedChallenge(steve, approval.clientPublicKey) }
        assertEquals(listOf(alex.uuid.toString()), approvals.pending().map { it.id })
    }

    @Test
    fun `denying turns the player away`() {
        val (steve, _) = waiting("Steve")
        val result = approvals.decide(steve.uuid.toString(), allow = false, actor = admin)
        assertTrue(result.success)
        verify { authHandler.notifyDenied(steve) }
        assertTrue(approvals.pending().isEmpty())
    }

    @Test
    fun `a request that is gone or unknown can't be decided`() {
        assertFalse(approvals.decide(UUID.randomUUID().toString(), allow = true, actor = admin).success)
        assertFalse(approvals.decide("not-a-uuid", allow = true, actor = admin).success)
    }
}
