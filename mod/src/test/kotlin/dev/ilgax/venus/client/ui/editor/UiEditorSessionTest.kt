package dev.ilgax.venus.client.ui.editor

import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.UiLayoutMode
import dev.ilgax.venus.client.ui.profile.UiModuleType
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.client.ui.profile.UiProfileStore
import org.junit.Test
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class UiEditorSessionTest {
    @Test
    fun `factory editing uses copy and supports undo redo apply`() {
        val controller = controller()
        val session = UiEditorSession(FactoryUiProfile.profile, controller)

        assertNotEquals("factory", session.draft.id)
        assertEquals("My Profile", session.draft.name)
        assertTrue(session.renameProfile("Operations"))
        assertTrue(session.canUndo)
        assertTrue(session.undo())
        assertEquals("My Profile", session.draft.name)
        assertTrue(session.redo())
        assertEquals("Operations", session.apply().name)
        assertEquals("Operations", controller.resolve(null).name)
    }

    @Test
    fun `grid edits reject overlap and add module to both layouts`() {
        val session = UiEditorSession(FactoryUiProfile.profile, controller())

        assertFalse(session.move("tps", UiLayoutMode.NORMAL, 3, 1))
        val page = assertNotNull(session.addPage())
        val module = assertNotNull(session.addModule(UiModuleType.METRIC_CARD, page.id))

        assertTrue(
            session.draft.normalLayout.placements
                .any { it.moduleId == module.id && it.pageId == page.id },
        )
        assertTrue(
            session.draft.compactLayout.placements
                .any { it.moduleId == module.id && it.pageId == page.id },
        )
    }

    @Test
    fun `profile controller assigns imports and protects factory`() {
        val controller = controller()
        val custom = controller.editableCopy(FactoryUiProfile.profile)
        controller.saveProfile(custom)
        controller.assignCurrentServer("Example.org", custom.id)

        assertEquals(custom.id, controller.resolve("example.org:25565").id)
        val imported = controller.importAsCopy(controller.export(custom))
        assertNotEquals(custom.id, imported.id)
        assertFailsWith<IllegalArgumentException> { controller.delete("factory") }

        controller.delete(custom.id)
        assertEquals(imported.id, controller.resolve("example.org").id)
    }

    @Test
    fun `resetting colors keeps the layout, and the other way round`() {
        val session = UiEditorSession(FactoryUiProfile.profile, controller())
        val before = session.draft
        session.change {
            it.copy(
                theme = it.theme.copy(accent = 0xFF112233.toInt(), danger = 0xFF445566.toInt(), spacing = 20, cornerRadius = 0),
                shell = it.shell.copy(showTopBar = false, backgroundOpacity = 0.2f),
            )
        }

        assertTrue(session.change(SectionDefaults::colors))
        assertEquals(before.theme.copy(spacing = 20, cornerRadius = 0), session.draft.theme)
        assertFalse(session.draft.shell.showTopBar)
        assertTrue(session.change(SectionDefaults::layout))
        assertEquals(before.theme, session.draft.theme)
        assertEquals(before.shell, session.draft.shell)
        // Nothing left to reset, and undo brings the change back.
        assertFalse(session.change(SectionDefaults::layout))
        assertTrue(session.undo())
        assertEquals(20, session.draft.theme.spacing)
    }

    @Test
    fun `resetting a card brings back its name and settings but not its place`() {
        val session = UiEditorSession(FactoryUiProfile.profile, controller())
        val tps = session.draft.modules.first { it.id == "tps" }
        session.renameModule("tps", "Speed")
        session.change { p ->
            p.copy(modules = p.modules.map { if (it.id == "tps") it.copy(settings = it.settings.copy(primaryMetric = "uptime")) else it })
        }
        assertTrue(session.move("tps", UiLayoutMode.NORMAL, 0, 20))

        assertTrue(session.change { SectionDefaults.card(it, "tps") })
        assertEquals(tps, session.draft.modules.first { it.id == "tps" })
        assertEquals(
            20,
            session.draft.normalLayout.placements
                .first { it.moduleId == "tps" }
                .row,
        )
    }

    @Test
    fun `resetting a page restores its own cards and leaves other pages alone`() {
        val session = UiEditorSession(FactoryUiProfile.profile, controller())
        val before = session.draft
        assertEquals(before, SectionDefaults.page(before, "dashboard"))

        val extra = assertNotNull(session.addPage())
        val kept = assertNotNull(session.addModule(UiModuleType.METRIC_CARD, extra.id))
        val added = assertNotNull(session.addModule(UiModuleType.STAT_GRAPH, "dashboard"))
        assertTrue(session.deleteModule("tps"))
        assertTrue(session.renamePage("dashboard", "Home"))

        assertTrue(session.change { SectionDefaults.page(it, "dashboard") })
        val draft = session.draft
        assertEquals("Dashboard", draft.pages.first { it.id == "dashboard" }.title)
        assertTrue(draft.modules.none { it.id == added.id })
        assertTrue(draft.modules.any { it.id == kept.id })
        assertEquals(before.modules.toSet(), draft.modules.filter { it.id != kept.id }.toSet())
        assertEquals(
            before.normalLayout.placements.toSet(),
            draft.normalLayout.placements
                .filter { it.moduleId != kept.id }
                .toSet(),
        )
        assertFalse(SectionDefaults.hasPage(extra.id))
    }

    private fun controller(): UiProfileController = UiProfileController(UiProfileStore(createTempDirectory("venus-ui-editor").toFile()))
}
