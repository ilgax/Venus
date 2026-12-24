package dev.ilgax.venus.client.ui.page.backups

import androidx.compose.runtime.Composable
import dev.ilgax.venus.client.ui.compose.node.Align
import dev.ilgax.venus.client.ui.compose.node.ButtonStyle
import dev.ilgax.venus.client.ui.compose.node.Colors
import dev.ilgax.venus.client.ui.compose.node.TextMeasurer
import dev.ilgax.venus.client.ui.compose.ui.Button
import dev.ilgax.venus.client.ui.compose.ui.Card
import dev.ilgax.venus.client.ui.compose.ui.Column
import dev.ilgax.venus.client.ui.compose.ui.Mod
import dev.ilgax.venus.client.ui.compose.ui.Row
import dev.ilgax.venus.client.ui.compose.ui.Text
import dev.ilgax.venus.client.ui.compose.ui.WAIT_REASON
import dev.ilgax.venus.client.ui.compose.ui.fillWidth
import dev.ilgax.venus.client.ui.compose.ui.height
import dev.ilgax.venus.client.ui.compose.ui.padding
import dev.ilgax.venus.client.ui.compose.ui.size
import dev.ilgax.venus.client.ui.compose.ui.weight
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.protocol.BackupRestoreState

/** The restore that waits or has just run, with Cancel restore until the restart and Dismiss afterwards. */
@Composable
internal fun RestoreBanner(
    state: BackupsState,
    restore: BackupRestoreState,
    innerWidth: Int,
    measurer: TextMeasurer,
) {
    val waiting = RestoreModel.waiting(restore)
    val label = if (waiting) "Cancel restore" else "Dismiss"
    val buttonWidth = BackupsModel.buttonWidth(measurer.width(label))
    val textWidth = innerWidth - buttonWidth - Space.XL * 2
    val lines = RestoreModel.lines(RestoreModel.detail(restore), textWidth, measurer)
    val height = (lines.size + 1) * BackupsModel.LINE_HEIGHT + Space.SM
    val color = RestoreModel.color(restore)
    Card(
        Mod.fillWidth().height(height).padding(Space.MD, Space.XS, Space.XS, Space.XS),
        border = Colors.withAlpha(color, 0.45f),
    ) {
        Row(Mod.fillWidth().weight(1f), gap = Space.SM, align = Align.Center) {
            Column(Mod.weight(1f)) {
                BannerLine(RestoreModel.headline(restore), color)
                lines.forEach { BannerLine(it, VenusTheme.TEXT_MUTED) }
            }
            Button(
                label,
                if (waiting) state::cancelRestore else state::dismissRestore,
                Mod.size(buttonWidth, BackupsModel.BUTTON_H),
                if (waiting) ButtonStyle.Secondary else ButtonStyle.Ghost,
                enabled = state.pendingRequestId == null,
                horizontalPadding = 0,
                disabledReason = WAIT_REASON,
            )
        }
    }
}

@Composable
private fun BannerLine(
    text: String,
    color: Int,
) {
    Row(Mod.fillWidth().height(BackupsModel.LINE_HEIGHT), align = Align.Center) { Text(text, Mod.weight(1f), color) }
}
