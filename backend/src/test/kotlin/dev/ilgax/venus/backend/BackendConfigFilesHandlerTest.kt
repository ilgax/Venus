package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.ConfigChange
import dev.ilgax.venus.protocol.ConfigContentPacket
import dev.ilgax.venus.protocol.ConfigFilesGetPacket
import dev.ilgax.venus.protocol.ConfigFilesPacket
import dev.ilgax.venus.protocol.ConfigReadPacket
import dev.ilgax.venus.protocol.ConfigResultPacket
import dev.ilgax.venus.protocol.ConfigSavePacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendConfigFilesHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private lateinit var server: Path
    private lateinit var handler: BackendConfigFilesHandler

    @BeforeTest
    fun setup() {
        server = createTempDirectory("venus-configs")
        file("bukkit.yml", "settings:\n  allow-end: true\n")
        file("plugins/Essentials/config.yml", "# Teleport delay in seconds.\nteleport-delay: 0\n")
        file("plugins/Essentials/userdata/abc.yml", "money: 5\n")
        file("plugins/Essentials/kits/kits.yml", "kits: {}\n")
        file("plugins/Venus/config.yml", "max_users: 2\n")
        file("plugins/Foo.jar", "jar")
        file("plugins/Foo/data.db", "db")
        file("plugins/Big/config.yml", "a: " + "x".repeat(600 * 1024) + "\n")
        val platform = mockk<BackendPlatform>(relaxed = true)
        every { platform.serverDirectory } returns server
        every { platform.dataDirectory } returns server.resolve("plugins/Venus")
        every { platform.addons() } returns null
        every { platform.sendData(player, any()) } answers {
            sent += secondArg<String>()
            Unit
        }
        handler = BackendConfigFilesHandler(platform, json)
    }

    private fun file(
        path: String,
        text: String,
    ) {
        val target = server.resolve(path)
        target.parent.createDirectories()
        target.writeText(text)
        Files.setLastModifiedTime(target, FileTime.fromMillis(1_800_000_000_000L))
    }

    private fun list(): ConfigFilesPacket {
        handler.handleList(player, ConfigFilesGetPacket("config_files_get", "l"))
        return json.decodeFromString(sent.last())
    }

    private fun read(
        path: String,
        offset: Int = 0,
    ): ConfigContentPacket {
        handler.handleRead(player, ConfigReadPacket("config_read", "r", path, offset))
        return json.decodeFromString(sent.last())
    }

    private fun save(
        path: String,
        modifiedAt: Long,
        vararg changes: ConfigChange,
    ): ConfigResultPacket {
        handler.handleSave(player, ConfigSavePacket("config_save", "s", path, modifiedAt, changes.toList()))
        return json.decodeFromString(sent.last())
    }

    @Test
    fun `the list has server and plugin configs but not player data, jars or Venus's own folder`() {
        val files = list()
        assertEquals("plugin", files.addonKind)
        assertEquals(
            listOf("bukkit.yml", "plugins/Big/config.yml", "plugins/Essentials/config.yml", "plugins/Essentials/kits/kits.yml"),
            files.files.map { it.path },
        )
        assertEquals(listOf("Server", "Big", "Essentials", "Essentials"), files.files.map { it.owner })
        assertTrue(files.files.single { it.owner == "Big" }.tooBig)
    }

    @Test
    fun `a file reads into values and saves in place`() {
        val content = read("plugins/Essentials/config.yml")
        assertNull(content.problem)
        val delay = content.values.single()
        assertEquals(listOf("teleport-delay"), delay.path)
        assertEquals("Teleport delay in seconds.", delay.comment)
        val result = save("plugins/Essentials/config.yml", content.modifiedAt, ConfigChange(listOf("teleport-delay"), "3"))
        assertTrue(result.success, result.message)
        assertEquals("# Teleport delay in seconds.\nteleport-delay: 3\n", server.resolve("plugins/Essentials/config.yml").readText())
    }

    @Test
    fun `saves are refused for bad values, stale reads and files the list doesn't offer`() {
        val content = read("plugins/Essentials/config.yml")
        assertFalse(save("plugins/Essentials/config.yml", content.modifiedAt, ConfigChange(listOf("teleport-delay"), "soon")).success)
        assertFalse(save("plugins/Essentials/config.yml", content.modifiedAt + 1, ConfigChange(listOf("teleport-delay"), "3")).success)
        assertFalse(save("plugins/Venus/config.yml", content.modifiedAt, ConfigChange(listOf("max_users"), "9")).success)
        assertFalse(save("../outside.yml", content.modifiedAt, ConfigChange(listOf("a"), "1")).success)
        assertNotNull(read("plugins/Venus/config.yml").problem)
        assertNotNull(read("plugins/Big/config.yml").problem)
        assertEquals("max_users: 2\n", server.resolve("plugins/Venus/config.yml").readText())
    }

    @Test
    fun `a big file comes in pages`() {
        file("plugins/Many/config.yml", (1..2000).joinToString("\n") { "key-$it: some value number $it" } + "\n")
        val first = read("plugins/Many/config.yml")
        assertEquals(2000, first.total)
        val next = assertNotNull(first.next)
        var offset: Int? = next
        var seen = first.values.size
        while (offset != null) {
            val page = read("plugins/Many/config.yml", offset)
            assertEquals(offset, page.offset)
            seen += page.values.size
            offset = page.next
        }
        assertEquals(2000, seen)
    }
}
