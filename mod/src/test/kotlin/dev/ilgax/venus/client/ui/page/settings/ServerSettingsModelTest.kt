package dev.ilgax.venus.client.ui.page.settings

import dev.ilgax.venus.protocol.ServerProperties
import dev.ilgax.venus.protocol.ServerProperty
import dev.ilgax.venus.protocol.ServerPropertyKind
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerSettingsModelTest {
    private fun packet(vararg properties: ServerProperty) =
        ServerSettingsPacket("server_settings", "r", properties.toList(), modifiedAt = 1)

    @Test
    fun `fields show colour codes as ampersands and the motd break as backslash n`() {
        val motd = "§6My Server\n§7second line & more"
        val shown = ServerSettingsModel.toField("motd", motd)
        assertEquals("&6My Server\\n&7second line & more", shown)
        assertEquals(motd, ServerSettingsModel.fromField("motd", shown))
        assertEquals("a\\nb", ServerSettingsModel.fromField("level-name", "a\\nb"))
        // Only a code letter after the ampersand makes a colour.
        assertEquals("a & b &z", ServerSettingsModel.fromField("level-name", "a & b &z"))
    }

    @Test
    fun `labels and counts read naturally`() {
        assertEquals("Survival", ServerSettingsModel.choiceLabel("survival"))
        assertEquals("1 unsaved change", ServerSettingsModel.changesLabel(1))
        assertEquals("3 unsaved changes", ServerSettingsModel.changesLabel(3))
        assertEquals(listOf("General", "World", "Players", "Network", "All keys"), ServerSettingsModel.tabLabels(null))
        assertEquals("Mods", ServerSettingsModel.tabLabels("Mods").last())
        assertEquals("Nothing on this tab in this server's server.properties.", ServerSettingsModel.emptyText(""))
        assertEquals("No setting matches \"zzz\".", ServerSettingsModel.emptyText("zzz"))
    }

    @Test
    fun `a tab lists its known keys in spec order and skips keys the file lacks`() {
        val rows =
            ServerSettingsModel.rows(
                packet(prop("pvp", "true"), prop("motd", "x"), prop("nonsense", "1")),
                ServerSettingsTab.GENERAL,
                "",
            )
        assertEquals(listOf("motd", "motd", "pvp"), rows.map { it.key })
        // The MOTD gets a preview row under it.
        assertEquals(listOf(false, true, false), rows.map { it.preview })
        assertNull(rows[1].field)
    }

    @Test
    fun `all keys lists the whole file and guesses the kind of unknown ones`() {
        val rows =
            ServerSettingsModel.rows(
                packet(prop("custom-flag", "true"), prop("custom-number", "5"), prop("custom-text", "hi"), prop("pvp", "false")),
                ServerSettingsTab.ALL,
                "",
            )
        assertEquals(listOf("custom-flag", "custom-number", "custom-text", "pvp"), rows.map { it.key })
        assertEquals(
            listOf(SettingsControl.BOOLEAN, SettingsControl.NUMBER, SettingsControl.TEXT, SettingsControl.BOOLEAN),
            rows.map { it.control },
        )
        assertNull(rows[0].spec)
    }

    @Test
    fun `the search matches key or label ignoring case`() {
        val all = packet(prop("max-players", "20"), prop("motd", "x"), prop("pvp", "true"), prop("server-port", "1"))
        assertEquals(listOf("max-players"), ServerSettingsModel.rows(all, ServerSettingsTab.ALL, "PLAYERS").map { it.key })
        // "Message of the day" is the label of motd.
        assertEquals(listOf("motd", "motd"), ServerSettingsModel.rows(all, ServerSettingsTab.ALL, "message").map { it.key })
        assertTrue(ServerSettingsModel.rows(all, ServerSettingsTab.ALL, "zzz").isEmpty())
    }

    @Test
    fun `each kind of key gets its control`() {
        val rows =
            ServerSettingsModel
                .rows(
                    packet(
                        prop("motd", "x"),
                        prop("gamemode", "survival"),
                        prop("max-players", "20"),
                        prop("pvp", "true"),
                        prop("view-distance", "10"),
                        prop("level-seed", "", readOnly = true),
                        prop("rcon.password", "", secret = true),
                    ),
                    ServerSettingsTab.ALL,
                    "",
                ).filter { !it.preview }
                .associate { it.key to it.control }
        assertEquals(SettingsControl.TEXT, rows["motd"])
        assertEquals(SettingsControl.CHOICE, rows["gamemode"])
        assertEquals(SettingsControl.NUMBER, rows["max-players"])
        assertEquals(SettingsControl.BOOLEAN, rows["pvp"])
        assertEquals(SettingsControl.RANGE, rows["view-distance"])
        assertEquals(SettingsControl.READ_ONLY, rows["level-seed"])
        assertEquals(SettingsControl.TEXT, rows["rcon.password"])
    }

    @Test
    fun `a motd that is too long to send has no preview`() {
        val rows = ServerSettingsModel.rows(packet(prop("motd", "", readOnly = true)), ServerSettingsTab.GENERAL, "")
        assertEquals(1, rows.size)
        assertEquals(SettingsControl.READ_ONLY, rows.single().control)
    }

    @Test
    fun `text rows take consecutive boxes of their pool and secrets their own`() {
        val props =
            listOf(
                prop("a", "x"),
                prop("b", "y"),
                prop("rcon.password", "", secret = true, hasValue = true),
                prop("c.secret", "", secret = true),
            )
        val rows = ServerSettingsModel.rows(packet(*props.toTypedArray()), ServerSettingsTab.ALL, "")
        assertEquals(
            listOf(SettingsFields.value(0), SettingsFields.value(1), SettingsFields.hidden(0), SettingsFields.unset(0)),
            rows.map { it.field },
        )
    }

    @Test
    fun `a long list wraps its boxes around the pool so neighbours never share one`() {
        val props = (0 until SettingsFields.VALUE_POOL + 5).map { prop("key$it", "v") }
        val rows = ServerSettingsModel.rows(packet(*props.toTypedArray()), ServerSettingsTab.ALL, "")
        assertEquals(SettingsFields.value(0), rows.first().field)
        assertEquals(SettingsFields.value(0), rows[SettingsFields.VALUE_POOL].field)
        // Any window of pool-size rows names each box once.
        assertEquals(
            SettingsFields.VALUE_POOL,
            rows
                .subList(3, 3 + SettingsFields.VALUE_POOL)
                .map { it.field }
                .toSet()
                .size,
        )
    }

    @Test
    fun `hints fall back to the key`() {
        val rows = ServerSettingsModel.rows(packet(prop("pvp", "true"), prop("custom", "1")), ServerSettingsTab.ALL, "")
        assertEquals("Lets players hurt each other.", ServerSettingsModel.hint(rows[0]))
        assertEquals("custom", ServerSettingsModel.hint(rows[1]))
    }

    @Test
    fun `range values clamp and clicks map to the track`() {
        val spec = ServerProperties.spec("view-distance")!!
        assertEquals(ServerPropertyKind.RANGE, spec.kind)
        assertEquals(10, ServerSettingsModel.rangeValue("10", spec))
        assertEquals(32, ServerSettingsModel.rangeValue("99", spec))
        assertEquals(3, ServerSettingsModel.rangeValue("abc", spec))
        assertEquals("10 chunks", ServerSettingsModel.rangeCaption(10, spec))
        assertEquals("32 chunks", ServerSettingsModel.rangeCaptionMax(spec))
        assertEquals(0f, ServerSettingsModel.rangeFraction(3, spec))
        assertEquals(1f, ServerSettingsModel.rangeFraction(32, spec))
        assertEquals(3, ServerSettingsModel.rangeAt(spec, 0f))
        assertEquals(32, ServerSettingsModel.rangeAt(spec, 1f))
        assertEquals(32, ServerSettingsModel.rangeAt(spec, 5f))
        assertEquals(18, ServerSettingsModel.rangeAt(spec, 0.5f))
    }

    @Test
    fun `risky keys ask first and turning online mode off asks loudest`() {
        assertNull(ServerSettingsModel.saveWarning(mapOf("pvp" to "false")))
        val port = ServerSettingsModel.saveWarning(mapOf("server-port" to "25566", "pvp" to "false"))
        assertNotNull(port)
        assertTrue(port.message.startsWith("Port decide how players reach the server"))
        assertEquals(false, port.danger)
        val offline = ServerSettingsModel.saveWarning(mapOf("online-mode" to "false"))
        assertNotNull(offline)
        assertTrue(offline.danger)
        assertTrue(offline.message.startsWith("Online mode off lets anyone join"))
        // Online mode turned on is risky but not the loudest warning.
        assertEquals(false, ServerSettingsModel.saveWarning(mapOf("online-mode" to "true"))?.danger)
    }

    @Test
    fun `the bar says the problem, then the hint, then the draft, then the saved state`() {
        assertEquals(
            BarLine("2 settings need fixing: A, B", BarTone.DANGER),
            ServerSettingsModel.barLine(listOf("A", "B"), "hint", listOf("a")),
        )
        assertEquals(BarLine("hint", BarTone.MUTED), ServerSettingsModel.barLine(emptyList(), "hint", listOf("a")))
        assertEquals(
            BarLine("2 unsaved changes: a, b. Applied on the next restart.", BarTone.TEXT),
            ServerSettingsModel.barLine(emptyList(), null, listOf("a", "b")),
        )
        assertEquals(
            BarLine("Saved to server.properties. Most settings apply on the next restart.", BarTone.MUTED),
            ServerSettingsModel.barLine(emptyList(), null, emptyList()),
        )
    }

    @Test
    fun `number steps stay inside the key's limits`() {
        val spec = ServerProperties.spec("view-distance")!!
        assertEquals(11, ServerSettingsModel.step(10, 1, spec))
        assertEquals(spec.min, ServerSettingsModel.step(spec.min, -1, spec))
        assertEquals(spec.max, ServerSettingsModel.step(spec.max + 5, 1, spec))
        assertEquals(spec.max, ServerSettingsModel.step(spec.max + 5, -1, spec))
    }
}
