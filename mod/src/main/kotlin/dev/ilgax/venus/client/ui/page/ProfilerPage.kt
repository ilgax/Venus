package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.SegmentThumb
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.module.ProfilerServices
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.PROFILE_DURATIONS
import dev.ilgax.venus.protocol.PROFILE_KIND_HEAP
import dev.ilgax.venus.protocol.PROFILE_SPIKE_MILLIS
import dev.ilgax.venus.protocol.PROFILE_STATE_CANCELLED
import dev.ilgax.venus.protocol.PROFILE_STATE_DONE
import dev.ilgax.venus.protocol.PROFILE_STATE_FAILED
import dev.ilgax.venus.protocol.PROFILE_STATE_RUNNING
import dev.ilgax.venus.protocol.PROFILE_STATE_STARTING
import dev.ilgax.venus.protocol.PROFILE_STATE_UPLOADING
import dev.ilgax.venus.protocol.ProfileRunPacket
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.ProfilerState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The Profiler page: starts spark CPU profiles (for a set time or until stopped, optionally only the lag
 * spikes) and heap summaries, shows the one in progress, and lists the recent ones with their viewer link.
 * The server runs spark and keeps the results; this page only sends requests and shows [ProfilerState].
 */
class ProfilerPage(
    private val services: ProfilerServices,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    private val toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
) : VenusPageContract {
    private var contentBounds = Bounds(0, 0, 0, 0)
    private val durationThumb = SegmentThumb()
    private val hovers = HoverSet()
    private var list: VenusList? = null

    /** Clickable areas drawn this frame, keyed by what they do. */
    private val buttons = mutableListOf<Pair<Bounds, () -> Unit>>()

    private var duration = PROFILE_DURATIONS[1]
    private var onlySpikes = false
    private var saveToFile = false

    private var requested = false
    private var requestedAt = 0L
    private var pendingRequestId: String? = null
    private var pendingKey: String? = null

    private fun inner(): Bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)

    override fun layout(contentBounds: Bounds) {
        this.contentBounds = contentBounds
    }

    override fun onEnter() {
        requested = false
        requestIfNeeded()
    }

    private fun supported(): Boolean = SessionState.serverProtocol.supports(VenusProtocol.PROFILER)

    private fun requestIfNeeded() {
        if (!SessionState.sessionActive || !supported()) {
            requested = false
            return
        }
        val active = ProfilerState.status.packet?.active
        val every = if (active != null) ACTIVE_REFRESH_MS else IDLE_REFRESH_MS
        if (!requested || System.currentTimeMillis() - requestedAt > every) requestStatus()
    }

    private fun requestStatus() {
        requested = true
        requestedAt = System.currentTimeMillis()
        services.requestStatus()
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        buttons.clear()
        val inner = inner()
        if (!SessionState.sessionActive) {
            requested = false
            emptyCard(g, font, inner, "access", "Authenticate to profile the server", "Your session is not active yet")
            return
        }
        if (!supported()) {
            emptyCard(
                g,
                font,
                inner,
                "profiler",
                "This server's Venus doesn't have the Profiler",
                "Update Venus on the server to use spark here",
            )
            return
        }
        requestIfNeeded()
        resolveResult()
        val view = ProfilerState.status
        val packet = view.packet
        val available = packet?.available ?: false
        val active = packet?.active
        var y = inner.y

        // Length, and Refresh on the right.
        val labels = PROFILE_DURATIONS.map(::durationLabel)
        val segBounds = Bounds(inner.x, y, VenusControls.segmentedWidth(font, labels), HEADER_HEIGHT)
        val picked = PROFILE_DURATIONS.indexOf(duration).coerceAtLeast(0)
        VenusControls.segmented(g, font, segBounds, labels, picked, durationThumb, hovers, mouseX, mouseY).forEachIndexed { i, b ->
            buttons += b to { duration = PROFILE_DURATIONS[i] }
        }
        val refresh = Bounds(inner.right - 70, y, 70, HEADER_HEIGHT)
        if (refresh.x > segBounds.right + VenusSpacing.SM) {
            button(g, font, refresh, "Refresh", "refresh", mouseX, mouseY, VenusControls.Style.GHOST) { requestStatus() }
        }
        y += HEADER_HEIGHT + VenusSpacing.SM

        // Options, then Start and Heap summary: on the same row when they fit.
        var chipX = inner.x
        chipX = toggleChip(g, font, "Only lag spikes (> $PROFILE_SPIKE_MILLIS ms)", chipX, y + 2, onlySpikes) { onlySpikes = !onlySpikes }
        chipX = toggleChip(g, font, "Save to file instead", chipX + 4, y + 2, saveToFile) { saveToFile = !saveToFile }
        val startW = font.width("Start profiler") + 22
        val heapW = font.width("Heap summary") + 22
        val buttonsW = startW + 4 + heapW
        if (chipX + VenusSpacing.SM + buttonsW > inner.right) y += BUTTON_H + VenusSpacing.SM
        val canStart = available && active == null
        val start = Bounds(inner.right - startW, y, startW, BUTTON_H)
        val heap = Bounds(start.x - 4 - heapW, y, heapW, BUTTON_H)
        actionButton(g, font, start, "Start profiler", "start", mouseX, mouseY, VenusControls.Style.PRIMARY, canStart) {
            send("start", "start", duration)
        }
        actionButton(g, font, heap, "Heap summary", "heap", mouseX, mouseY, VenusControls.Style.SECONDARY, canStart) {
            confirm(
                "Take a heap summary?",
                "spark counts what fills the server's memory. The server can pause for a moment while it does.",
                { send("heap", "heap", 0) },
                ModalKind.WARN,
            )
        }
        y += BUTTON_H + VenusSpacing.SM

        // The profile in progress, or a line about where results go.
        if (active != null) {
            val card = Bounds(inner.x, y, inner.width, ACTIVE_HEIGHT)
            renderActive(g, font, card, active, view.receivedAt, mouseX, mouseY)
            y = card.bottom + VenusSpacing.SM
        } else {
            val (caption, color) =
                when {
                    view.error != null -> view.error to VenusTheme.DANGER
                    packet == null && System.currentTimeMillis() - requestedAt > LOAD_TIMEOUT_MS ->
                        "The server didn't answer; try Refresh" to VenusTheme.WARNING
                    packet == null -> "Asking the server about spark..." to VenusTheme.TEXT_DISABLED
                    !available -> (packet.reason ?: "spark isn't available here.") to VenusTheme.WARNING
                    saveToFile ->
                        "spark saves the result in its folder on the server; open it at spark.lucko.me" to
                            VenusTheme.TEXT_DISABLED
                    else -> "spark uploads the result and gives a link to its viewer" to VenusTheme.TEXT_DISABLED
                }
            VenusDraw.textTruncated(g, font, caption, inner.x, y + 1, inner.width, color)
            y += LINE_HEIGHT + VenusSpacing.SM
        }

        // Recent profiles.
        val listBounds = Bounds(inner.x, y, inner.width, (inner.bottom - y).coerceAtLeast(ROW_HEIGHT))
        val list =
            this.list?.takeIf { it.bounds == listBounds }
                ?: VenusList(listBounds, rowHeight = ROW_HEIGHT).also { fresh ->
                    fresh.scrollOffset = this.list?.scrollOffset ?: 0
                    this.list = fresh
                }
        val recent = packet?.recent.orEmpty()
        val empty = if (packet == null) "" else "No profiles yet. Start one above."
        list.render(g, mouseX, mouseY, recent.size, scrollbarForList(list) { recent.size }, empty) { index, row, hovered ->
            renderRecent(g, font, row.inset(0, 1), recent[index], hovered, mouseX, mouseY)
        }
    }

    private fun renderActive(
        g: GuiGraphicsExtractor,
        font: Font,
        card: Bounds,
        run: ProfileRunPacket,
        receivedAt: Long,
        mouseX: Int,
        mouseY: Int,
    ) {
        VenusDraw.card(g, card, VenusTheme.SURFACE, VenusDraw.withAlpha(VenusTheme.ACCENT, 0.45f))
        VenusDraw.roundRect(g, Bounds(card.x + 10, card.y + 11, 6, 6), VenusTheme.ACCENT, 3)
        val textX = card.x + 24
        var textRight = card.right - 10
        val stoppable = run.kind != PROFILE_KIND_HEAP && (run.state == PROFILE_STATE_RUNNING || run.state == PROFILE_STATE_STARTING)
        if (stoppable) {
            val stopLabel = if (run.saveToFile || saveToFile) "Stop & save" else "Stop & upload"
            val stopW = font.width(stopLabel) + 22
            val stop = Bounds(card.right - 10 - stopW, card.centerY - BUTTON_H / 2, stopW, BUTTON_H)
            val cancel = Bounds(stop.x - 4 - CANCEL_W, stop.y, CANCEL_W, BUTTON_H)
            actionButton(g, font, stop, stopLabel, "stop", mouseX, mouseY, VenusControls.Style.PRIMARY) { send("stop", "stop", 0) }
            actionButton(g, font, cancel, "Cancel", "cancel", mouseX, mouseY, VenusControls.Style.DANGER) {
                confirm(
                    "Cancel the profile?",
                    "spark throws it away; nothing is uploaded or saved.",
                    { send("cancel", "cancel", 0) },
                    ModalKind.DANGER,
                )
            }
            textRight = cancel.x - 8
        }
        val now = System.currentTimeMillis()
        val remaining = run.remainingSeconds
        val headline =
            when (run.state) {
                PROFILE_STATE_STARTING -> "Starting the ${kindLabel(run)}..."
                PROFILE_STATE_UPLOADING -> run.message.ifBlank { "Uploading..." }
                else ->
                    if (run.kind == PROFILE_KIND_HEAP) {
                        "Reading the heap..."
                    } else if (remaining != null) {
                        val left = (remaining - ((now - receivedAt) / 1000).toInt()).coerceAtLeast(0)
                        "CPU profile running, ${clock(left)} left"
                    } else {
                        "CPU profile running for ${clock(((now - run.startedAt) / 1000).toInt().coerceAtLeast(0))}, until stopped"
                    }
            }
        VenusDraw.textTruncated(g, font, headline, textX, card.y + 8, textRight - textX, VenusTheme.TEXT)
        VenusDraw.textTruncated(
            g,
            font,
            details(run, withTime = true),
            textX,
            card.y + 8 + font.lineHeight + 4,
            textRight - textX,
            VenusTheme.TEXT_DISABLED,
        )
    }

    private fun renderRecent(
        g: GuiGraphicsExtractor,
        font: Font,
        rb: Bounds,
        run: ProfileRunPacket,
        hovered: Boolean,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hovered) VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
        val color =
            when (run.state) {
                PROFILE_STATE_DONE -> VenusTheme.SUCCESS
                PROFILE_STATE_FAILED -> VenusTheme.DANGER
                PROFILE_STATE_CANCELLED -> VenusTheme.TEXT_DISABLED
                else -> VenusTheme.ACCENT
            }
        VenusDraw.roundRect(g, Bounds(rb.x + 8, rb.centerY - 3, 6, 6), color, 3)
        var right = rb.right - 6
        val list = this.list
        val reachable = list != null && list.bounds.contains(rb.centerX, rb.centerY)
        val link = run.link
        val file = run.file
        if (reachable && link != null) {
            val copy = Bounds(right - SMALL_W, rb.centerY - BUTTON_H / 2, SMALL_W, BUTTON_H)
            val open = Bounds(copy.x - 4 - SMALL_W, copy.y, SMALL_W, BUTTON_H)
            button(g, font, copy, "Copy", "copy:${run.id}", mouseX, mouseY, VenusControls.Style.GHOST) {
                UiRuntime.copyToClipboard(link)
                toast(ToastKind.SUCCESS, "Link copied", link)
            }
            button(g, font, open, "Open", "open:${run.id}", mouseX, mouseY) { UiRuntime.openLink(link) }
            right = open.x - 8
        } else if (reachable && file != null) {
            val copyW = font.width("Copy path") + 16
            val copy = Bounds(right - copyW, rb.centerY - BUTTON_H / 2, copyW, BUTTON_H)
            button(g, font, copy, "Copy path", "copy:${run.id}", mouseX, mouseY, VenusControls.Style.GHOST) {
                UiRuntime.copyToClipboard(file)
                toast(ToastKind.SUCCESS, "Path copied", "Download it in Files and open it at spark.lucko.me.")
            }
            right = copy.x - 8
        }
        val textX = rb.x + 22
        val top = rb.y + 5
        val time = EventsPage.formatWhen(run.startedAt)
        VenusDraw.textRight(g, font, time, right, top, VenusTheme.TEXT_DISABLED)
        val title =
            if (run.kind == PROFILE_KIND_HEAP) {
                "Heap summary"
            } else {
                "CPU profile, ${if (run.durationSeconds > 0) EventsPage.formatSeconds(run.durationSeconds) else "until stopped"}"
            }
        VenusDraw.textTruncated(g, font, title, textX, top, right - 8 - font.width(time) - textX, VenusTheme.TEXT)
        val outcome =
            when (run.state) {
                PROFILE_STATE_DONE -> link ?: file?.let { "Saved: $it" } ?: run.message
                else -> run.message
            }
        VenusDraw.textTruncated(
            g,
            font,
            listOf(details(run, withTime = false), outcome).filter { it.isNotBlank() }.joinToString("  ·  "),
            textX,
            top + font.lineHeight + 3,
            right - textX,
            if (run.state == PROFILE_STATE_FAILED) VenusTheme.DANGER else VenusTheme.TEXT_DISABLED,
        )
    }

    // ---- Requests ----

    private fun send(
        key: String,
        action: String,
        seconds: Int,
    ) {
        if (pendingRequestId != null) return
        pendingKey = key
        pendingRequestId = services.action(action, seconds, onlySpikes && action == "start", saveToFile)
    }

    private fun resolveResult() {
        val requestId = pendingRequestId ?: return
        val result = ProfilerState.result?.takeIf { it.requestId == requestId } ?: return
        pendingRequestId = null
        pendingKey = null
        if (result.success) {
            toast(ToastKind.SUCCESS, "Profiler", result.message)
        } else {
            toast(ToastKind.DANGER, "Couldn't do that", result.message)
        }
        requestStatus()
    }

    // ---- Drawing helpers ----

    /** A pill that switches an option; returns its right edge. */
    private fun toggleChip(
        g: GuiGraphicsExtractor,
        font: Font,
        label: String,
        x: Int,
        y: Int,
        on: Boolean,
        onClick: () -> Unit,
    ): Int {
        val width = VenusDraw.chip(g, font, label, x, y, if (on) VenusTheme.ACCENT else VenusTheme.TEXT_DISABLED, CHIP_H)
        buttons += Bounds(x, y, width, CHIP_H) to onClick
        return x + width
    }

    private fun emptyCard(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        icon: String,
        message: String,
        subtext: String?,
    ) {
        VenusDraw.card(g, bounds, VenusTheme.SURFACE, VenusTheme.BORDER)
        VenusEmptyState(bounds)
            .apply {
                this.icon = icon
                this.message = message
                this.subtext = subtext
            }.render(g, font)
    }

    private fun button(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style = VenusControls.Style.SECONDARY,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        VenusControls.button(g, font, bounds, label, hovers.value(key, bounds.contains(mouseX, mouseY)), style, enabled)
        if (enabled) buttons += bounds to onClick
    }

    /** A button for a server request: disabled while another one runs, "..." while its own does. */
    private fun actionButton(
        g: GuiGraphicsExtractor,
        font: Font,
        bounds: Bounds,
        label: String,
        key: String,
        mouseX: Int,
        mouseY: Int,
        style: VenusControls.Style,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) {
        val running = pendingKey == key
        button(g, font, bounds, if (running) "..." else label, key, mouseX, mouseY, style, enabled && pendingRequestId == null, onClick)
    }

    // ---- Input ----

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        buttons.lastOrNull { it.first.contains(x, y) }?.let {
            it.second()
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val list = this.list ?: return false
        if (!list.bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        list.scroll(
            -scrollY.toInt(),
            ProfilerState.status.packet
                ?.recent
                ?.size ?: 0,
        )
        return true
    }

    internal companion object {
        const val HEADER_HEIGHT = 22
        const val LINE_HEIGHT = 12
        const val ROW_HEIGHT = 32
        const val BUTTON_H = 18
        const val CHIP_H = 14
        const val ACTIVE_HEIGHT = 36
        const val SMALL_W = 44
        const val CANCEL_W = 52
        const val LOAD_TIMEOUT_MS = 6_000L
        const val ACTIVE_REFRESH_MS = 2_000L
        const val IDLE_REFRESH_MS = 15_000L

        fun durationLabel(seconds: Int): String = if (seconds == 0) "Until stopped" else EventsPage.formatSeconds(seconds)

        fun kindLabel(run: ProfileRunPacket): String = if (run.kind == PROFILE_KIND_HEAP) "heap summary" else "CPU profile"

        /** m:ss */
        fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

        /** Who started it, and the options it ran with. */
        fun details(
            run: ProfileRunPacket,
            withTime: Boolean,
        ): String =
            listOfNotNull(
                "by ${run.startedBy}" + if (withTime) " at ${EventsPage.formatWhen(run.startedAt)}" else "",
                "only lag spikes".takeIf { run.onlySpikes },
                "to a file".takeIf { run.saveToFile },
            ).joinToString("  ·  ")
    }
}
