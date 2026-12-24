package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendChatHandler
import dev.ilgax.venus.protocol.CHAT_KIND_SAY
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import org.bukkit.event.server.ServerCommandEvent
import java.util.UUID
import kotlin.test.Test

class PaperChatListenerTest {
    private val chat = mockk<BackendChatHandler>(relaxed = true)
    private val listener = PaperChatListener(chat) { emptyList() }

    private fun player(allowed: Boolean): Player =
        mockk {
            every { name } returns "Alex"
            every { uniqueId } returns UUID(0, 1)
            every { hasPermission(any<String>()) } returns allowed
        }

    private fun typed(
        player: Player,
        line: String,
    ) = listener.onPlayerCommand(
        mockk<PlayerCommandPreprocessEvent> {
            every { this@mockk.player } returns player
            every { message } returns line
        },
    )

    @Test
    fun `say and me are chat, private messages and refused commands are not`() {
        typed(player(true), "/me waves")
        typed(player(true), "/msg Sam secret")
        typed(player(true), "/tell Sam secret")
        typed(player(false), "/say not allowed")

        verify(exactly = 1) { chat.record(CHAT_KIND_SAY, "Alex", UUID(0, 1), "* Alex waves") }
        verify(exactly = 1) { chat.record(any(), any(), any(), any()) }
    }

    @Test
    fun `say from the console is a broadcast`() {
        val console = mockk<ConsoleCommandSender> { every { hasPermission(any<String>()) } returns true }

        listener.onServerCommand(
            mockk<ServerCommandEvent> {
                every { sender } returns console
                every { command } returns "say restart soon"
            },
        )

        verify { chat.record(CHAT_KIND_SAY, "Server", null, "[Server] restart soon") }
    }
}
