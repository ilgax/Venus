package dev.ilgax.venus.client.ui.page.chat

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.page.console.ConsoleRecorder
import dev.ilgax.venus.protocol.CHAT_KIND_CHAT
import dev.ilgax.venus.protocol.CHAT_KIND_JOIN
import dev.ilgax.venus.protocol.ChatEntry
import dev.ilgax.venus.protocol.ChatMessagesPacket
import dev.ilgax.venus.protocol.ChatResultPacket
import dev.ilgax.venus.state.ChatState
import dev.ilgax.venus.state.ChatView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatTabTest {
    private var subscriptions = 0
    private val sent = mutableListOf<String>()

    private val session =
        object : ChatSession {
            override val active = true
            override var supported = true
            override val view: ChatView get() = ChatState.view

            override fun markSeen() = ChatState.markSeen()

            override fun unsubscribed() = ChatState.unsubscribed()
        }

    private val state =
        ChatPageState(
            session,
            subscribe = {
                subscriptions++
                ChatState.subscribed()
            },
            sendMessage = {
                sent += it
                "r${sent.size}"
            },
        )

    @AfterTest
    fun tearDown() = ChatState.reset()

    private fun entry(
        id: Long,
        text: String,
        kind: String = CHAT_KIND_CHAT,
    ) = ChatEntry(id, 0, kind, "Alex", "00000000-0000-0000-0000-000000000001", text)

    private fun receive(
        vararg entries: ChatEntry,
        history: Boolean = false,
    ) = ChatState.update(ChatMessagesPacket("chat_messages", entries.toList(), history, reset = history))

    @Test
    fun `history is not unread, new lines are until the tab is shown`() {
        state.poll(showing = false)
        state.poll(showing = false)
        receive(entry(1, "old"), history = true)
        assertEquals(0, ChatState.view.unread)
        receive(entry(2, "new"), entry(3, "newer"))
        assertEquals(2, ChatState.view.unread)
        state.poll(showing = true)

        assertEquals(0, ChatState.view.unread)
        assertEquals(1, subscriptions)
    }

    @Test
    fun `commands are refused in the box and a refusal brings the message back`() {
        state.poll(showing = true)
        state.updateDraft("/op Alex")
        state.send()
        assertEquals(ChatPageState.SLASH_HINT, state.refusal)
        assertTrue(sent.isEmpty())

        state.updateDraft("hello")
        state.send()
        assertEquals("", state.draft)
        ChatState.updateResult(ChatResultPacket("chat_result", "r1", false, "Too fast"))
        state.poll(showing = true)

        assertEquals("Too fast", state.refusal)
        assertEquals("hello", state.draft)
    }

    @Test
    fun `long messages wrap into rows`() {
        val rows = ChatModel.rows(listOf(entry(1, "one two three four")), 50, FakeMeasurer::width) { 0 }

        assertTrue(rows.size > 1)
        assertEquals(listOf(true) + List(rows.size - 1) { false }, rows.map { it.first })
        assertEquals("one two three four", rows.joinToString(" ") { it.text })
    }

    @Test
    fun `the tab draws chat and quieter lines`() {
        state.poll(showing = true)
        receive(entry(1, "hello there"), entry(2, "Alex joined the game", CHAT_KIND_JOIN), history = true)
        state.poll(showing = true)
        val host = ComposeHost(FakeMeasurer)
        host.setContent { ChatContent(state, 480, FakeMeasurer, { false }) {} }
        host.setBounds(Bounds(0, 0, 480, 300))
        host.frame(16_000_000)
        NodeRenderer.draw(host.root, ConsoleRecorder())

        val texts = texts(host.root)
        assertTrue("hello there" in texts, texts.toString())
        assertTrue("Alex joined the game" in texts)
        // The name leads only the spoken line.
        assertEquals(1, texts.count { it == "Alex" })
        assertNull(state.refusal)
        host.dispose()
    }

    private fun texts(node: VNode): List<String> = listOfNotNull((node as? TextNode)?.text) + node.children.flatMap(::texts)
}
