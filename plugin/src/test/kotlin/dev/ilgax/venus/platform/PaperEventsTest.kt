package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.EventCommand
import io.mockk.every
import io.mockk.mockk
import org.bukkit.command.Command
import org.bukkit.command.CommandMap
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperEventsTest {
    private val known = mutableMapOf<String, Command>()
    private val runs = mutableListOf<Triple<String, String, String>>()

    private fun commands(): PaperEventCommands {
        val map = mockk<CommandMap>()
        every { map.knownCommands } returns known
        every { map.register(any<String>(), any<Command>()) } answers {
            val command = secondArg<Command>()
            known["${firstArg<String>()}:${command.name}"] = command
            known[command.name] = command
            true
        }
        val plugin = mockk<JavaPlugin>(relaxed = true)
        every { plugin.server.commandMap } returns map
        every { plugin.server.onlinePlayers } returns emptyList()
        return PaperEventCommands(plugin) { name, player, args -> runs += Triple(name, player, args) }
    }

    @Test
    fun `vanilla commands are namespaced, nested ones too`() {
        assertEquals("minecraft:give Bob stone 1", vanillaCommand("give Bob stone 1"))
        assertEquals(
            "minecraft:execute as run at run run minecraft:tp @s 1 2 3",
            vanillaCommand("execute as run at run run tp @s 1 2 3"),
        )
        assertEquals("minecraft:kick Bob please run away", vanillaCommand("kick Bob please run away"))
    }

    @Test
    fun `ids and numbers are made plain`() {
        assertEquals("stone", shortId("minecraft:stone"))
        assertEquals("mod:stone", shortId("mod:stone"))
        assertEquals("20", plainNumber(20.0))
        assertEquals("17.33", plainNumber(17.333))
        assertEquals("0", plainNumber(0.0))
    }

    @Test
    fun `the plan removes unwanted names and skips taken ones`() {
        val plan =
            planEventCommands(
                setOf("old", "kept"),
                listOf(EventCommand("kept", false), EventCommand("new", false), EventCommand("home", false)),
            ) { it == "home" }

        assertEquals(setOf("old"), plan.remove)
        assertEquals(listOf("new"), plan.add.map { it.name })
    }

    @Test
    fun `commands are added and removed, and other commands are never replaced`() {
        val other = mockk<Command>()
        known["essentials:home"] = other
        known["tp"] = other
        val commands = commands()

        commands.set(listOf(EventCommand("shop", false), EventCommand("home", false), EventCommand("tp", false)))

        assertTrue("shop" in known && "venus:shop" in known)
        assertFalse("home" in known)
        assertSame(other, known["tp"])
        assertTrue(commands.taken("home"))
        assertFalse(commands.taken("shop"))

        commands.set(emptyList())

        assertEquals(setOf("essentials:home", "tp"), known.keys)
    }

    @Test
    fun `operator commands refuse other players and report who ran them`() {
        val commands = commands()
        commands.set(listOf(EventCommand("shop", true)))
        val command = known.getValue("shop")
        val player = mockk<Player>()
        every { player.name } returns "Bob"
        every { player.isOp } returns false
        val console = mockk<ConsoleCommandSender>()
        every { console.isOp } returns true

        assertFalse(command.testPermissionSilent(player))
        command.execute(player, "shop", arrayOf("a"))
        command.execute(console, "shop", arrayOf("a", "b"))
        commands.set(listOf(EventCommand("shop", false)))
        command.execute(player, "shop", emptyArray())

        assertEquals(listOf(Triple("shop", "", "a b"), Triple("shop", "Bob", "")), runs)
    }
}
