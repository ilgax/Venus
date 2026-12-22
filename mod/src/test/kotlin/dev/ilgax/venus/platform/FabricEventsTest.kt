package dev.ilgax.venus.platform

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import dev.ilgax.venus.backend.EventCommand
import io.mockk.every
import io.mockk.mockk
import net.minecraft.SharedConstants
import net.minecraft.commands.CommandSourceStack
import net.minecraft.server.Bootstrap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FabricEventsTest {
    private companion object {
        init {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }

    private val dispatcher = CommandDispatcher<CommandSourceStack>()
    private val runs = mutableListOf<Triple<String, String, String>>()
    private var operator = false
    private val commands = FabricEventCommands({ operator }) { name, player, args -> runs += Triple(name, player, args) }
    private val console =
        mockk<CommandSourceStack> {
            every { entity } returns null
            every { player } returns null
        }

    @Test
    fun `ids and numbers are made plain`() {
        assertEquals("the_nether", shortId("minecraft:the_nether"))
        assertEquals("mod:moon", shortId("mod:moon"))
        assertEquals("20", plainNumber(20.0))
        assertEquals("17.33", plainNumber(17.333))
    }

    @Test
    fun `commands run with their arguments and stop working when no longer wanted`() {
        assertTrue(commands.set(dispatcher, listOf(EventCommand("shop", false))))
        dispatcher.execute("shop", console)
        dispatcher.execute("shop buy two", console)

        assertEquals(listOf(Triple("shop", "", ""), Triple("shop", "", "buy two")), runs)
        assertFalse(commands.set(dispatcher, listOf(EventCommand("shop", false))))
        assertTrue(commands.set(dispatcher, emptyList()))
        assertFailsWith<Exception> { dispatcher.execute("shop", console) }
    }

    @Test
    fun `a new dispatcher gets the commands again`() {
        commands.set(null, listOf(EventCommand("shop", false)))
        commands.register(dispatcher)

        dispatcher.execute("shop", console)

        assertEquals(1, runs.size)
    }

    @Test
    fun `other commands are never replaced, namespaced ones included`() {
        val own = dispatcher.register(LiteralArgumentBuilder.literal("home"))
        dispatcher.register(LiteralArgumentBuilder.literal("mod:warp"))

        commands.set(dispatcher, listOf(EventCommand("home", false), EventCommand("warp", false), EventCommand("shop", false)))

        assertSame(own, dispatcher.root.getChild("home"))
        assertNull(own.command)
        assertNull(dispatcher.root.getChild("warp"))
        assertTrue(commands.taken(dispatcher, "home"))
        assertTrue(commands.taken(dispatcher, "warp"))
        assertFalse(commands.taken(dispatcher, "shop"))
    }
}
