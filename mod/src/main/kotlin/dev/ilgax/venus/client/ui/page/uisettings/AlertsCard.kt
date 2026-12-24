package dev.ilgax.venus.client.ui.page.uisettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Eyebrow
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.Switch
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.compose.ui.width
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.MAX_ALERT_TPS
import dev.ilgax.venus.protocol.MIN_ALERT_TPS
import dev.ilgax.venus.state.AlertKind

/** The alert settings as the card reads and changes them; tests use a fake. */
interface AlertsSession {
    fun isOn(kind: AlertKind): Boolean

    fun set(
        kind: AlertKind,
        on: Boolean,
    )

    var tpsThreshold: Int

    /** Connected to a server whose Venus sends no TPS or backup alerts. */
    val serverTooOld: Boolean
}

class AlertsCardState(
    private val session: AlertsSession,
    private val onThresholdChange: () -> Unit,
) {
    var switches by mutableStateOf<Map<AlertKind, Boolean>>(emptyMap())
        private set
    var threshold by mutableStateOf(0)
        private set
    var serverTooOld by mutableStateOf(false)
        private set

    /** Copies the settings into state. Call once per frame while the page shows. */
    fun poll() {
        val current = AlertKind.entries.associateWith(session::isOn)
        if (current != switches) switches = current
        threshold = session.tpsThreshold
        serverTooOld = session.serverTooOld
    }

    fun set(
        kind: AlertKind,
        on: Boolean,
    ) {
        session.set(kind, on)
        poll()
    }

    fun step(by: Int) {
        val next = (threshold + by).coerceIn(MIN_ALERT_TPS, MAX_ALERT_TPS)
        if (next == threshold) return
        session.tpsThreshold = next
        poll()
        onThresholdChange()
    }
}

private const val STEP_W = 20
private const val VALUE_W = 24

private fun label(kind: AlertKind): String =
    when (kind) {
        AlertKind.ACCESS -> "Access requests"
        AlertKind.LOW_TPS -> "Low TPS"
        AlertKind.BACKUP_FAILED -> "Failed backups"
    }

/** The "Alerts" section of the settings: what gets a toast while the panel is closed. */
@Composable
internal fun AlertsCard(
    state: AlertsCardState,
    cardWidth: Int,
) {
    val rows = AlertKind.entries.size + 1 + if (state.serverTooOld) 2 else 0
    val height = UiSettingsModel.CARD_PAD * 2 + UiSettingsModel.SWITCH_STEP * (rows + 1)
    Card(Mod.width(cardWidth).height(height).padding(UiSettingsModel.CARD_PAD), gap = UiSettingsModel.ROW_GAP) {
        Eyebrow("Alerts", VenusTheme.TEXT_MUTED)
        Text("While the panel is closed", Mod.fillWidth(), VenusTheme.TEXT_DISABLED)
        AlertKind.entries.forEach { kind ->
            Row(Mod.fillWidth().height(UiSettingsModel.ROW_HEIGHT), align = Align.Center) {
                Switch(state.switches[kind] == true, { state.set(kind, it) }, label = label(kind))
            }
        }
        Row(Mod.fillWidth().height(UiSettingsModel.ROW_HEIGHT), gap = Space.XS, align = Align.Center) {
            Text("Low TPS is under", Mod.weight(1f), VenusTheme.TEXT_MUTED)
            val button = Mod.size(STEP_W, UiSettingsModel.ROW_HEIGHT)
            Button("-", { state.step(-1) }, button, ButtonStyle.Ghost, horizontalPadding = 0)
            Column(Mod.width(VALUE_W), align = Align.Center) { Text(state.threshold.toString()) }
            Button("+", { state.step(1) }, button, ButtonStyle.Ghost, horizontalPadding = 0)
        }
        if (state.serverTooOld) {
            Text("Low TPS and backup alerts need", Mod.fillWidth(), VenusTheme.WARNING)
            Text("a newer Venus on the server", Mod.fillWidth(), VenusTheme.WARNING)
        }
    }
}
