package dev.ilgax.venus.client.ui.component

import dev.ilgax.venus.client.ui.UiTestFixture
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.VenusModalRequest
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals

class ComponentRenderSmokeTest : UiTestFixture() {
    @Test
    fun `empty state renders optional subtext`() {
        VenusEmptyState(Bounds(0, 0, 100, 40))
            .apply {
                message = "Empty"
                subtext = "Try again"
            }.render(graphics, font)
    }

    @Test
    fun `player and console rows render semantic variants`() {
        val bounds = Bounds(0, 0, 180, 24)
        VenusPlayerHead(0, 0, "uuid").render(graphics, true)
        VenusPlayerHead(0, 0, "uuid").render(graphics, false)
        VenusPlayerRow(bounds, "Player", "uuid", online = true, operator = true).render(graphics, font, true, false)
        VenusPlayerRow(bounds, "Offline", "uuid", online = false, operator = false).render(graphics, font, false, true, false)
        listOf("INFO", "WARN", "ERROR", "DEBUG", "CUSTOM").forEach { level ->
            VenusConsoleLine(bounds, "12:00", level, "[$level] line").render(graphics, font, selected = true)
        }
        VenusConsoleLine(bounds, "", "INFO", "full line", "a.b.Logger", "message").render(graphics, font)
        verify { graphics.drawString(font, "[Logger/INFO]", any(), any(), any(), false) }
        verify { graphics.drawString(font, "message", any(), any(), any(), false) }
    }

    @Test
    fun `modal exposes semantic accents and click regions`() {
        ModalKind.entries.forEach { kind ->
            var confirmed = 0
            var cancelled = 0
            val modal =
                VenusModal(
                    Bounds(10, 20, 220, 120),
                    VenusModalRequest(
                        kind = kind,
                        title = "Title",
                        message = "A message that wraps across the modal",
                        onConfirm = { confirmed++ },
                        onCancel = { cancelled++ },
                    ),
                )
            modal.tick(16f)
            modal.render(graphics, font)
            val confirm = modal.confirmBounds(font)
            val cancel = modal.cancelBounds(font)
            assertEquals(true, confirm.contains(confirm.centerX, confirm.centerY))
            assertEquals(true, cancel.contains(cancel.centerX, cancel.centerY))
        }
    }
}
