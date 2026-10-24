package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ServerSettingsGetPacket
import dev.ilgax.venus.protocol.ServerSettingsPacket
import dev.ilgax.venus.protocol.ServerSettingsResultPacket
import dev.ilgax.venus.protocol.ServerSettingsSavePacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.UUID
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackendServerSettingsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private val commands = mutableListOf<String>()
    private lateinit var server: Path
    private lateinit var handler: BackendServerSettingsHandler

    private val original =
        "#Minecraft server properties\r\n" +
            "#Thu Oct 22 12:00:00 UTC 2026\r\n" +
            "motd=\\u00A76My Server\\nsecond line\r\n" +
            "difficulty=easy\r\n" +
            "level-type=minecraft\\:normal\r\n" +
            "max-players=20\r\n" +
            "rcon.password=hunter2\r\n" +
            "white-list=false\r\n" +
            "some-mod-key=hello \\\r\n" +
            "    world\r\n" +
            "online-mode=true"

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-properties")
        properties().writeText(original)
        Files.setLastModifiedTime(properties(), FileTime.fromMillis(1_800_000_000_000L))
        val platform = mockk<BackendPlatform>(relaxed = true)
        every { platform.serverDirectory } returns server
        every { platform.runServerCommand(any()) } answers {
            commands += firstArg<String>()
            true
        }
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        handler = BackendServerSettingsHandler(platform, json)
    }

    private fun properties(): Path = server.resolve("server.properties")

    private fun get(): ServerSettingsPacket {
        handler.handleGet(player, ServerSettingsGetPacket("server_settings_get", "g${sent.size}"))
        return json.decodeFromString(sent.last())
    }

    private fun save(
        changes: Map<String, String>,
        modifiedAt: Long = get().modifiedAt,
    ): ServerSettingsResultPacket {
        handler.handleSave(player, ServerSettingsSavePacket("server_settings_save", "s${sent.size}", changes, modifiedAt))
        return json.decodeFromString(sent.last())
    }

    @Test
    fun `the panel gets every key in order, escapes undone and secrets withheld`() {
        val properties = get().properties.associateBy { it.key }
        assertEquals(
            listOf("motd", "difficulty", "level-type", "max-players", "rcon.password", "white-list", "some-mod-key", "online-mode"),
            get().properties.map { it.key },
        )
        assertEquals("§6My Server\nsecond line", properties.getValue("motd").value)
        assertEquals("minecraft:normal", properties.getValue("level-type").value)
        assertEquals("hello world", properties.getValue("some-mod-key").value)
        val password = properties.getValue("rcon.password")
        assertTrue(password.secret)
        assertEquals("", password.value)
        assertTrue(password.hasValue)
        assertFalse(sent.last().contains("hunter2"))
    }

    @Test
    fun `saving changes only the edited lines and keeps comments and line breaks`() {
        val result = save(mapOf("max-players" to "50", "motd" to "§cRed: hi", "some-mod-key" to "one line"))
        assertTrue(result.success, result.message)
        val expected =
            original
                .replace("max-players=20", "max-players=50")
                .replace("motd=\\u00A76My Server\\nsecond line", "motd=\\u00A7cRed\\: hi")
                .replace("some-mod-key=hello \\\r\n    world", "some-mod-key=one line")
        assertEquals(expected, properties().readText())
        assertEquals("§cRed: hi", get().properties.single { it.key == "motd" }.value)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `difficulty and the whitelist also apply at once`() {
        val result = save(mapOf("difficulty" to "hard", "white-list" to "true", "online-mode" to "false"))
        assertTrue(result.success, result.message)
        assertEquals(listOf("minecraft:difficulty hard", "minecraft:whitelist on"), commands)
        assertEquals(listOf("difficulty", "white-list"), result.applied)
        val text = properties().readText()
        assertTrue("difficulty=hard\r\n" in text && "white-list=true\r\n" in text && text.endsWith("online-mode=false"))
    }

    @Test
    fun `bad values, unknown keys and a file changed meanwhile are refused`() {
        val loaded = get().modifiedAt
        assertFalse(save(mapOf("difficulty" to "extreme")).success)
        assertFalse(save(mapOf("max-players" to "lots")).success)
        assertFalse(save(mapOf("online-mode" to "yes")).success)
        assertFalse(save(mapOf("level-type" to "a\nb")).success)
        assertFalse(save(mapOf("not-there" to "1")).success)
        Files.setLastModifiedTime(properties(), FileTime.fromMillis(loaded + 5_000))
        val stale = save(mapOf("max-players" to "30"), loaded)
        assertFalse(stale.success)
        assertTrue(stale.message.contains("changed since"))
        assertEquals(original, properties().readText())
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `a secret can be replaced without being read`() {
        assertTrue(save(mapOf("rcon.password" to "n3w pass")).success)
        assertTrue("rcon.password=n3w pass\r\n" in properties().readText())
    }

    @Test
    fun `a missing file says so`() {
        Files.delete(properties())
        val packet = get()
        assertTrue(packet.properties.isEmpty())
        assertNotNull(packet.problem)
        assertTrue(packet.problem!!.contains("no server.properties"))
    }
}
