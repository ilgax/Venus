package dev.ilgax.venus.client.ui.page.logs

import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.module.LogReadRequest
import dev.ilgax.venus.client.ui.module.ServerLogServices
import dev.ilgax.venus.client.ui.page.console.ConsoleLevel
import dev.ilgax.venus.client.ui.page.console.ConsoleRecorder
import dev.ilgax.venus.protocol.LOG_KIND_CRASH
import dev.ilgax.venus.protocol.LOG_KIND_LATEST
import dev.ilgax.venus.protocol.LogFileEntry
import dev.ilgax.venus.protocol.LogFilesPacket
import dev.ilgax.venus.protocol.LogPagePacket
import dev.ilgax.venus.state.LogFilesView
import dev.ilgax.venus.state.LogPageView
import dev.ilgax.venus.state.ServerLogState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LogsTabTest {
    private val reads = mutableListOf<LogReadRequest>()
    private val cancels = mutableListOf<String>()
    private val copied = mutableListOf<String>()
    private var now = 0L
    private var ids = 0

    private val session =
        object : LogsSession {
            override val active = true
            override val supported = true
            override val files: LogFilesView get() = ServerLogState.files
            override val page: LogPageView get() = ServerLogState.page
            override val copy: LogPageView get() = ServerLogState.copy
        }

    private val services =
        ServerLogServices(
            requestFiles = { "files".also(ServerLogState::beginFiles) },
            read = { request ->
                reads += request
                "r${++ids}".also { if (request.copy) ServerLogState.beginCopy(it) else ServerLogState.beginPage(it) }
            },
            cancel = {
                cancels += it
                ServerLogState.cancelPage()
            },
        )

    private val state = LogsPageState(session, services, { copied += it }, clock = { now })
    private val latest = LogFileEntry("log:latest.log", "latest.log", LOG_KIND_LATEST, 2048, 0)
    private val crash = LogFileEntry("crash:c.txt", "c.txt", LOG_KIND_CRASH, 10, 0)

    @AfterTest
    fun tearDown() = ServerLogState.reset()

    private fun answer(
        vararg lines: String,
        from: Int = 0,
        total: Int = lines.size,
        headline: List<String> = emptyList(),
    ) {
        ServerLogState.updatePage(LogPagePacket("server_log_page", "r$ids", lines.toList(), from, total, headline = headline))
        state.poll(showing = true)
    }

    @Test
    fun `the list is asked for once the tab is shown and arrives in parts`() {
        state.poll(showing = false)
        assertEquals(null, ServerLogState.files.requestId)
        state.poll(showing = true)
        ServerLogState.updateFiles(LogFilesPacket("server_logs", "files", listOf(latest), done = false))
        ServerLogState.updateFiles(LogFilesPacket("server_logs", "files", listOf(crash)))
        state.poll(showing = true)

        assertEquals(listOf(latest, crash), state.files.files)
    }

    @Test
    fun `a log opens at its end and a crash report at its top`() {
        state.poll(showing = true)
        state.openFile(latest)
        assertEquals(LogReadRequest(latest.id), reads.last())
        state.close()
        state.openFile(crash)

        assertEquals(LogReadRequest(crash.id, from = 0), reads.last())
    }

    @Test
    fun `paging asks for the lines before and after the page`() {
        state.poll(showing = true)
        state.openFile(latest)
        answer("a", "b", from = 600, total = 1000)
        state.older()
        assertEquals(600, reads.last().before)
        answer("c", "d", from = 200, total = 1000)
        state.newer()

        assertEquals(202, reads.last().from)
    }

    @Test
    fun `the search waits for typing to stop, and a read can be cancelled`() {
        state.poll(showing = true)
        state.openFile(latest)
        answer("a")
        state.updateSearch("bo")
        state.updateSearch("boom")
        state.poll(showing = true)
        assertEquals(1, reads.size)
        now = 1_000
        state.poll(showing = true)
        assertEquals("boom", reads.last().query)

        state.cancel()

        assertEquals(listOf("r2"), cancels)
        assertTrue(state.cancelled)
        state.selectLevel(ConsoleLevel.ERROR)
        assertEquals(2, reads.last().level)
    }

    @Test
    fun `copy report copies the whole answer`() {
        state.poll(showing = true)
        state.openFile(crash)
        answer("one")
        state.copyReport()
        assertTrue(reads.last().copy)
        ServerLogState.updatePage(LogPagePacket("server_log_page", "r2", listOf("one", "two"), total = 2))
        state.poll(showing = true)

        assertEquals(listOf("one\ntwo"), copied)
        assertEquals("Report copied", state.copyNote)
    }

    @Test
    fun `the list and a report with its headline are drawn`() {
        state.poll(showing = true)
        ServerLogState.updateFiles(LogFilesPacket("server_logs", "files", listOf(latest, crash)))
        state.poll(showing = true)
        val host = ComposeHost(FakeMeasurer)
        host.setContent { LogsContent(state, 480, 11) {} }
        host.setBounds(Bounds(0, 0, 480, 300))

        fun draw(): ConsoleRecorder {
            state.poll(showing = true)
            host.frame(++frames * 16_000_000L)
            return ConsoleRecorder().also { NodeRenderer.draw(host.root, it) }
        }
        assertTrue("Crash" in draw().badges)
        assertTrue("latest.log" in texts(host.root))

        state.openFile(crash)
        draw()
        answer("[12:00:00] [Server thread/ERROR]: Boom", "\tat a.b", headline = listOf("Description: Ticking entity"))
        val drawn = draw()

        assertEquals(listOf("ERROR", ""), drawn.lines.map { it.line.level })
        assertEquals(
            "Boom",
            drawn.lines
                .first()
                .line.message,
        )
        assertTrue("Description: Ticking entity" in texts(host.root))
        host.dispose()
    }

    private var frames = 0

    private fun texts(node: VNode): List<String> = listOfNotNull((node as? TextNode)?.text) + node.children.flatMap(::texts)
}
