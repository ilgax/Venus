package dev.ilgax.venus.state

import dev.ilgax.venus.client.ui.page.settings.ServerSettingsModel
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerSettingsPacket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerSettingsStateTest {
    @AfterTest
    fun reset() = ServerSettingsState.reset()

    private fun answer(requestId: String) =
        ServerSettingsPacket("server_settings", requestId, listOf(ServerProperty("difficulty", "easy")), modifiedAt = 5)

    @Test
    fun `only the latest answer counts and errors land where they belong`() {
        ServerSettingsState.beginStatus("s1")
        ServerSettingsState.beginStatus("s2")
        ServerSettingsState.updateStatus(answer("s1"))
        assertNull(ServerSettingsState.status.packet)
        ServerSettingsState.updateStatus(answer("s2"))
        assertEquals(5, ServerSettingsState.status.packet?.modifiedAt)

        ServerSettingsState.updateError("s2", "nope")
        assertEquals("nope", ServerSettingsState.status.error)
        assertNull(ServerSettingsState.result)
        ServerSettingsState.updateError("save-1", "busy")
        assertEquals("busy", ServerSettingsState.result?.message)
    }

    @Test
    fun `fields show colour codes as ampersands and the motd break as backslash n`() {
        val motd = "§6My Server\n§7second line & more"
        val shown = ServerSettingsModel.toField("motd", motd)
        assertEquals("&6My Server\\n&7second line & more", shown)
        assertEquals(motd, ServerSettingsModel.fromField("motd", shown))
        assertEquals("a\\nb", ServerSettingsModel.fromField("level-name", "a\\nb"))
    }
}
