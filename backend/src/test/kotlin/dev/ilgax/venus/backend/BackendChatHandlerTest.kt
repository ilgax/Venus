package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.CHAT_KIND_JOIN
import dev.ilgax.venus.protocol.CHAT_KIND_PANEL
import dev.ilgax.venus.protocol.ChatMessagesPacket
import dev.ilgax.venus.protocol.ChatResultPacket
import dev.ilgax.venus.protocol.ChatSendPacket
import dev.ilgax.venus.protocol.ChatSubscribePacket
import dev.ilgax.venus.protocol.MAX_CHAT_HISTORY
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackendChatHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val platform = mockk<BackendPlatform>(relaxed = true)
    private val sessions = mockk<SessionManager>(relaxed = true)
    private val activity = mockk<BackendActivityLog>(relaxed = true)
    private val alex = BackendPlayer(UUID.randomUUID(), "Alex")
    private val sent = mutableListOf<String>()
    private var now = 1_000L
    private val chat = BackendChatHandler(platform, json, sessions, activity) { now }

    init {
        every { platform.player(alex.uuid) } returns alex
        every { sessions.isActive(alex.uuid) } returns true
        every { platform.sendData(alex, any()) } answers { sent += secondArg<String>() }
        every { platform.broadcastPlain(any()) } returns true
    }

    private fun messages() = sent.filter { "chat_messages" in it }.map { json.decodeFromString(ChatMessagesPacket.serializer(), it) }

    private fun send(text: String): ChatResultPacket {
        chat.handleSend(alex, ChatSendPacket("chat_send", "r", text))
        return json.decodeFromString(ChatResultPacket.serializer(), sent.last())
    }

    private fun subscribe() = chat.handleSubscribe(alex, ChatSubscribePacket("chat_subscribe"))

    @Test
    fun `subscribing sends the history and later flushes only what is new`() {
        chat.onChat("Sam", UUID.randomUUID(), "hi")
        subscribe()
        chat.record(CHAT_KIND_JOIN, "Kim", null, "\u00A7eKim joined the game")
        chat.flush()
        chat.flush()

        val (history, fresh) = messages()
        assertTrue(history.history && history.reset)
        assertEquals(listOf("hi"), history.messages.map { it.text })
        assertFalse(fresh.history)
        assertEquals(listOf("Kim joined the game"), fresh.messages.map { it.text })
        assertEquals(2, messages().size)
    }

    @Test
    fun `an empty history is still sent`() {
        subscribe()

        assertEquals(emptyList(), messages().single().messages)
    }

    @Test
    fun `only the newest lines are kept and the history fits packets`() {
        repeat(MAX_CHAT_HISTORY + 20) { chat.onChat("Sam", UUID.randomUUID(), "$it " + "x".repeat(200)) }
        subscribe()

        val packets = messages()
        assertTrue(packets.size > 1)
        assertTrue(sent.all { it.toByteArray().size <= MAX_PACKET_SIZE })
        assertEquals(listOf(true) + List(packets.size - 1) { false }, packets.map { it.reset })
        val all = packets.flatMap { it.messages }
        assertEquals(MAX_CHAT_HISTORY, all.size)
        assertTrue(all.first().text.startsWith("20 "))
    }

    @Test
    fun `a panel message is broadcast as plain text, kept and logged`() {
        val result = send("  &a hello \u00A7cthere ")

        assertTrue(result.success)
        verify { platform.broadcastPlain("[Panel] [Alex] &a hello there") }
        verify { activity.record(alex, "console", "said \"&a hello there\" in chat") }
        subscribe()
        assertEquals(
            CHAT_KIND_PANEL,
            messages()
                .single()
                .messages
                .single()
                .kind,
        )
    }

    @Test
    fun `commands and blank messages are refused without a broadcast`() {
        assertTrue("Live tab" in send(" /op Alex").message)
        assertFalse(send("\u00A7a/op Alex").success)
        assertFalse(send("   ").success)
        verify(exactly = 0) { platform.broadcastPlain(any()) }
        verify(exactly = 0) { activity.record(alex, any(), any()) }
    }

    @Test
    fun `sending is rate limited`() {
        repeat(BackendChatHandler.RATE_LIMIT) { assertTrue(send("m$it").success) }
        assertFalse(send("one more").success)
        now += BackendChatHandler.RATE_WINDOW_MS
        assertTrue(send("later").success)
    }

    @Test
    fun `a subscriber whose session ended gets nothing more`() {
        subscribe()
        every { sessions.isActive(alex.uuid) } returns false
        chat.onChat("Sam", UUID.randomUUID(), "secret")
        chat.flush()

        assertEquals(1, messages().size)
    }
}
