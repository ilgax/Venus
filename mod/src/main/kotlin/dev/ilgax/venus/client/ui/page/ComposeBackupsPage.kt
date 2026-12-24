package dev.ilgax.venus.client.ui.page

import androidx.compose.runtime.mutableIntStateOf
import dev.ilgax.venus.client.ui.compose.ComposePage
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.runtime.TextFieldSpec
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.module.BackupServices
import dev.ilgax.venus.client.ui.page.backups.BackupsContent
import dev.ilgax.venus.client.ui.page.backups.BackupsFields
import dev.ilgax.venus.client.ui.page.backups.BackupsModel
import dev.ilgax.venus.client.ui.page.backups.BackupsSession
import dev.ilgax.venus.client.ui.page.backups.BackupsState
import dev.ilgax.venus.client.ui.page.backups.BackupsUiSnapshot
import dev.ilgax.venus.client.ui.shell.QuickAction
import dev.ilgax.venus.protocol.BackupRestoreInfoPacket
import dev.ilgax.venus.protocol.BackupResultPacket
import dev.ilgax.venus.protocol.EventResultPacket
import dev.ilgax.venus.protocol.EventRule
import dev.ilgax.venus.protocol.VenusProtocol
import dev.ilgax.venus.state.BackupState
import dev.ilgax.venus.state.BackupStatusView
import dev.ilgax.venus.state.EventState
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget

/**
 * The Backups page built with Compose: the pick chips, jars, Keep and Cap with Save, Back up now, the
 * backup being made, the list of backups with Keep and Delete and the nightly Events rule, as
 * the classic `BackupsPage` does and with the same constructor. All the logic lives in [BackupsState] and
 * [BackupsModel]; `BackupsContent` draws it. This class connects them to the screen: it feeds the
 * session into the state every frame and hosts the two native number boxes.
 *
 * Call [dispose] when the page is thrown away.
 */
class ComposeBackupsPage(
    services: BackupServices,
    saveRule: (EventRule) -> String = { "" },
    confirm: (String, String, () -> Unit, ModalKind) -> Unit = { _, _, action, _ -> action() },
    toast: (ToastKind, String, String) -> Unit = { _, _, _ -> },
    failed: (String, String, () -> Unit) -> Unit = { title, message, _ -> toast(ToastKind.DANGER, title, message) },
    /** Always asks: restoring ignores the setting that skips confirm dialogs. */
    confirmRestore: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
    requestRules: () -> String = { "" },
) : VenusPageContract {
    override val compose: ComposePage get() = page

    private val state: BackupsState =
        BackupsState(
            session = BackupsSessionView,
            requestStatus = services.requestStatus,
            saveSettings = services.saveSettings,
            action = services.action,
            saveRule = saveRule,
            requestRules = requestRules,
            confirm = confirm,
            toast = toast,
            failed = failed,
            restorePreview = services.restorePreview,
            confirmRestore = confirmRestore,
        )
    private val width = mutableIntStateOf(0)
    private val height = mutableIntStateOf(0)
    private val measurer: TextMeasurer = BackupsFontMeasurer()
    private val page: ComposePage =
        ComposePage(
            { BackupsContent(state, width.intValue, height.intValue, measurer) },
            listOf(
                TextFieldSpec(BackupsFields.KEEP, BackupsModel.DEFAULT_KEEP_PLACEHOLDER, maxLength = BackupsModel.NUMBER_LENGTH),
                TextFieldSpec(BackupsFields.CAP, BackupsModel.CAP_PLACEHOLDER, maxLength = BackupsModel.NUMBER_LENGTH),
            ),
        )

    /** The page's native text boxes (Keep, then Cap), for the screen to add as widgets. */
    fun widgets(): List<AbstractWidget> = page.widgets()

    override fun quickActions(): List<QuickAction> =
        if (BackupState.status.packet != null &&
            state.pendingRequestId == null
        ) {
            listOf(QuickAction("Back up now") { state.start() })
        } else {
            emptyList()
        }

    /** A plain copy of the page's state, for tests. */
    internal fun currentUiState(): BackupsUiSnapshot = state.snapshot()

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

    override fun onLeave() = page.onLeave()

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

    /** Stops the page's composition; it cannot be used afterwards. */
    fun dispose() = page.dispose()
}

/** Measures text with the game's font, for the controls that size themselves to their labels. */
private class BackupsFontMeasurer : TextMeasurer {
    override fun width(text: String): Int = UiRuntime.font().width(text)

    override val lineHeight: Int get() = UiRuntime.font().lineHeight
}

/** The session as the Backups page reads it: straight from [SessionState], [BackupState] and [EventState]. */
private object BackupsSessionView : BackupsSession {
    override val active: Boolean get() = SessionState.sessionActive
    override val supported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.BACKUPS)
    override val eventsSupported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.EVENTS)
    override val restoreSupported: Boolean get() = SessionState.serverProtocol.supports(VenusProtocol.BACKUP_RESTORE)
    override val restorePreview: BackupRestoreInfoPacket? get() = BackupState.restorePreview
    override val status: BackupStatusView get() = BackupState.status
    override val result: BackupResultPacket? get() = BackupState.result
    override val ruleResult: EventResultPacket? get() = EventState.result
    override val rules: List<EventRule> get() = EventState.rules.rules
    override val rulesKnown: Boolean get() = EventState.rules.let { it.loaded && !it.loading }
    override val serverTime: String get() = EventState.rules.serverTime
}
