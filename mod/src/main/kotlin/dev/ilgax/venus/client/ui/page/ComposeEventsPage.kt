package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.EventServices
import dev.ilgax.venus.client.ui.page.events.EventsContent
import dev.ilgax.venus.client.ui.page.events.EventsFields
import dev.ilgax.venus.client.ui.page.events.EventsPageState
import dev.ilgax.venus.client.ui.page.events.EventsSession
import dev.ilgax.venus.client.ui.page.events.EventsUiSnapshot
import dev.ilgax.venus.client.ui.page.events.PlayerPlace
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.MAX_EVENT_BLOCK_INPUTS
import dev.ilgax.venus.protocol.MAX_EVENT_CRON_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_RULE_NAME_LENGTH
import dev.ilgax.venus.protocol.MAX_EVENT_TEXT_LENGTH
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.EventBlocksView
import dev.ilgax.venus.state.EventHistoryView
import dev.ilgax.venus.state.EventRulesView
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Events page built with Compose: the Rules and History tabs, the rule form with its trigger and
 * its block editor (a palette and a stack of blocks that are dragged into, between and out of), and a
 * script run's log, as the classic `EventsPage` does and with the same constructor. All the logic lives in
 * [EventsPageState] and its models; `EventsContent` and `EventBlocksContent` draw it. This class connects
 * them to the screen: it feeds the session into the state every frame and hosts the native text boxes.
 *
 * The form's boxes are declared up front, apart from the blocks': those are named after their block (see
 * [EventsFields]) and come from a pool that makes a box when a field scrolls into view and none is free.
 * Dragging a block goes through [mouseDragged], which the screen calls while
 * a button is held.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeEventsPage(
    services: EventServices,
    confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
    undoToast: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.SUCCESS, title, message) },
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: EventsPageState =
        EventsPageState(
            session = EventsSessionView,
            requestRules = services.requestRules,
            requestHistory = services.requestHistory,
            save = services.save,
            action = services.action,
            confirm = confirm,
            toast = toast,
            copyToClipboard = { UiRuntime.copyToClipboard(it) },
            openUrl = { UiRuntime.openLink(it) },
            undoToast = undoToast,
            requestBlocks = services.requestBlocks,
            saveBlock = services.saveBlock,
            deleteBlock = services.deleteBlock,
            position = ::playerPlace,
        )
    private val width = mutableIntStateOf(0)
    private val height = mutableIntStateOf(0)
    private val measurer: TextMeasurer = EventsFontMeasurer()
    private val page: ComposePage =
        ComposePage({ EventsContent(state, width.intValue, height.intValue, measurer) }, eventsFieldSpecs())

    init {
        state.blocks.fieldFocused = page::hasFocusedField
        state.blocks.focusedField = page::focusedFieldKey
    }

    /** The page's native text boxes so far, for the screen to add as widgets; it takes later ones from [compose]. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    /** The name of the rule or block being edited while it has unsaved changes, so closing the panel can warn first. */
    fun unsavedName(): String? = state.unsavedName

    /** The page's state, for tests. */
    internal val stateForTest: EventsPageState get() = state

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): EventsUiSnapshot = state.snapshot()

    override fun layout(contentBounds: Bounds) {
        width.intValue = contentBounds.width
        height.intValue = contentBounds.height
        page.layout(contentBounds)
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        state.poll()
        page.render(g, font, mouseX, mouseY, partialTick)
    }

    override fun onEnter() {
        state.onEnter()
        page.onEnter()
    }

    override fun onLeave() {
        state.onLeave()
        page.onLeave()
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean = page.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseClicked(mouseX, mouseY, button)

    override fun mouseReleased(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean = page.mouseReleased(mouseX, mouseY, button)

    /** The pointer moved with a button held: a block being dragged follows it. */
    fun mouseDragged(
        mouseX: Double,
        mouseY: Double,
    ): Boolean = page.mouseDragged(mouseX, mouseY)

    override fun trail(): List<String> {
        if (state.editing) return listOf(state.name.ifBlank { if (state.defining) "New block" else "New rule" })
        val run = state.logRun ?: return emptyList()
        return listOf("${run.ruleName} log")
    }

    override fun back(): Boolean = state.back()

    override fun showPath(shown: Boolean) {
        state.pathShown = shown
    }

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** The boxes the page declares, the blocks' as a pool. */
private fun eventsFieldSpecs(): List<TextFieldSpec> =
    listOf(
        TextFieldSpec(EventsFields.NAME, "Name, e.g. Nightly restart", maxLength = MAX_EVENT_RULE_NAME_LENGTH),
        TextFieldSpec(EventsFields.COOLDOWN, "0", maxLength = EVENT_COOLDOWN_LENGTH),
        TextFieldSpec(EventsFields.TRIGGER, maxLength = maxOf(MAX_EVENT_TEXT_LENGTH, MAX_EVENT_CRON_LENGTH)),
        TextFieldSpec(EventsFields.TEST_PLAYER, maxLength = MAX_EVENT_RULE_NAME_LENGTH),
        TextFieldSpec(EventsFields.TEST_ONLINE, maxLength = EVENT_COOLDOWN_LENGTH),
        TextFieldSpec(EventsFields.TEST_TPS, maxLength = EVENT_COOLDOWN_LENGTH),
        TextFieldSpec(EventsFields.TEST_MESSAGE, maxLength = MAX_EVENT_TEXT_LENGTH),
        TextFieldSpec(EventsFields.SEARCH, maxLength = MAX_EVENT_RULE_NAME_LENGTH),
        TextFieldSpec(EventsFields.AREA_WORLD, maxLength = MAX_EVENT_TEXT_LENGTH),
        TextFieldSpec(EventsFields.AREA_FROM, maxLength = MAX_EVENT_RULE_NAME_LENGTH),
        TextFieldSpec(EventsFields.AREA_TO, maxLength = MAX_EVENT_RULE_NAME_LENGTH),
        TextFieldSpec(EventsFields.BLOCK, maxLength = MAX_EVENT_TEXT_LENGTH, pooled = true),
    ) +
        (0 until MAX_EVENT_BLOCK_INPUTS).map { TextFieldSpec(EventsFields.input(it), maxLength = MAX_INPUT_NAME_LENGTH) } +
        (0 until EventsFields.TEST_EXTRA_BOXES).map { TextFieldSpec(EventsFields.testExtra(it), maxLength = MAX_EVENT_TEXT_LENGTH) }

/** Where the player stands, for an area's corners. */
private fun playerPlace(): PlayerPlace? {
    val player = Minecraft.getInstance().player ?: return null
    val world =
        player
            .level()
            .dimension()
            .identifier()
            .toString()
    val at = player.blockPosition()
    return PlayerPlace(world.removePrefix("minecraft:"), at.x, at.y, at.z)
}

private const val MAX_INPUT_NAME_LENGTH = 16
private const val EVENT_COOLDOWN_LENGTH = 6

/** Measures text with the game's font, for the controls that size themselves to their labels. */
private class EventsFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Events page reads it: straight from [SessionState] and [EventState]. */
private object EventsSessionView : EventsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.EVENTS)
    override val supportsExtras: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.EVENT_EXTRAS)
    override val ownBlocks: EventBlocksView get() = EventState.blocks
    override val supportsProfiler: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.PROFILER)
    override val supportsBackups: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.BACKUPS)
    override val supportsBlocks: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.EVENT_BLOCKS)
    override val supportsLogic: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.EVENT_LOGIC)
    override val rules: EventRulesView get() = EventState.rules
    override val history: EventHistoryView get() = EventState.history
    override val result: EventResultPacket? get() = EventState.result
}
