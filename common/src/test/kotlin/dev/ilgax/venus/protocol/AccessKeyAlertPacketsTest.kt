package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AccessKeyAlertPacketsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `the key list round trips, with unknown times left out`() {
        val packet =
            AccessKeysPacket(
                "access_keys",
                "r1",
                listOf(AccessKeyEntry("SHA256:abc", "Steve", online = true), AccessKeyEntry("SHA256:def", "Alex", 1, "console", 2)),
                2,
            )
        assertEquals(packet, json.decodeFromString<AccessKeysPacket>(json.encodeToString(AccessKeysPacket.serializer(), packet)))
    }

    @Test
    fun `revoke and subscribe refuse fields out of bounds`() {
        assertFailsWith<IllegalArgumentException> { AccessRevokePacket("access_revoke", "r1", "") }
        assertFailsWith<IllegalArgumentException> {
            AccessRevokePacket("access_revoke", "r1", "x".repeat(MAX_ACCESS_FINGERPRINT_LENGTH + 1))
        }
        assertFailsWith<IllegalArgumentException> { AlertSubscribePacket("alert_subscribe", 0) }
        assertFailsWith<IllegalArgumentException> { AlertSubscribePacket("alert_subscribe", 21) }
    }

    @Test
    fun `a subscription without a threshold uses the default`() {
        val packet = json.decodeFromString<AlertSubscribePacket>("""{"type":"alert_subscribe"}""")
        assertEquals(DEFAULT_ALERT_TPS, packet.tpsThreshold)
    }

    @Test
    fun `both features are announced`() {
        assertTrue(VenusProtocol.ACCESS_KEYS in VenusProtocol.CAPABILITIES)
        assertTrue(VenusProtocol.ALERTS in VenusProtocol.CAPABILITIES)
    }
}
