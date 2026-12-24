package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.KeyInfoStore
import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.AccessKeysGetPacket
import dev.ilgax.venus.protocol.AccessKeysPacket
import dev.ilgax.venus.protocol.AccessResultPacket
import dev.ilgax.venus.protocol.AccessRevokePacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackendAccessKeysHandlerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private val authHandler = mockk<BackendAuthHandler>(relaxed = true)
    private val sessions = SessionManager()
    private val sent = mutableListOf<String>()
    private val ended = mutableListOf<UUID>()
    private val admin = BackendPlayer(UUID.randomUUID(), "Admin")
    private val steve = BackendPlayer(UUID.randomUUID(), "Steve")
    private lateinit var keyInfo: KeyInfoStore
    private lateinit var approvals: BackendApprovalService
    private lateinit var handler: BackendAccessKeysHandler

    @Before
    fun setup() {
        AuthorizedKeys.init(folder.root)
        keyInfo = KeyInfoStore(folder.root.toPath().resolve("info.json"), mockk(relaxed = true), { 5_000 }, Executor { it.run() })
        approvals = BackendApprovalService(platform, authHandler, sessions, { ended += it }, keyInfo = keyInfo)
        handler = BackendAccessKeysHandler(platform, json, sessions, approvals, keyInfo)
        every { platform.sendData(any(), capture(sent)) } returns Unit
        listOf(admin, steve).forEach { player -> every { platform.player(player.uuid) } returns player }
    }

    private fun signIn(player: BackendPlayer): String {
        val key: PublicKey = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public
        AuthorizedKeys.authorize(Base64.getEncoder().encodeToString(key.encoded), player.name)
        sessions.activate(player.uuid, key)
        return Handshake.fingerprint(key)
    }

    private fun lastKeys() = json.decodeFromString<AccessKeysPacket>(sent.last())

    private fun revoke(fingerprint: String): AccessResultPacket {
        sent.clear()
        handler.handleRevoke(admin, AccessRevokePacket("access_revoke", "r2", fingerprint))
        return json.decodeFromString<AccessResultPacket>(sent.first())
    }

    @Test
    fun `the list marks the asker and who is online`() {
        val own = signIn(admin)
        val other = signIn(steve)
        sessions.deactivate(steve.uuid)
        keyInfo.used(other)

        handler.handleGet(admin, AccessKeysGetPacket("access_keys_get", "r1"))

        val (first, second) = lastKeys().keys
        assertEquals(own, first.fingerprint)
        assertTrue(first.you && first.online)
        assertEquals(other, second.fingerprint)
        assertFalse(second.you || second.online)
        assertEquals("Steve", second.playerName)
        assertEquals(5_000L, second.lastUsed)
        assertEquals(2, lastKeys().total)
    }

    @Test
    fun `revoking a key ends its session and sends the shorter list`() {
        signIn(admin)
        val other = signIn(steve)

        assertTrue(revoke(other).success)

        assertEquals(listOf(steve.uuid), ended)
        assertFalse(sessions.isActive(steve.uuid))
        verify { authHandler.notifyRevoked(steve) }
        assertEquals(1, lastKeys().keys.size)
    }

    @Test
    fun `the last key stays and an unknown fingerprint revokes nothing`() {
        val own = signIn(admin)
        assertFalse(revoke("SHA256:nope").success)
        assertFalse(revoke(own).success)
        assertEquals(1, AuthorizedKeys.count())
        assertTrue(sessions.isActive(admin.uuid))
    }
}
