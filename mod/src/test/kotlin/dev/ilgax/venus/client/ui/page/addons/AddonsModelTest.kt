package dev.ilgax.venus.client.ui.page.addons

import dev.ilgax.venus.state.AddonInstalledView
import dev.ilgax.venus.state.AddonSearchView
import dev.ilgax.venus.state.AddonVersionsView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AddonsModelTest {
    @Test
    fun `counts and sizes are shortened`() {
        assertEquals("999", AddonsModel.formatCount(999))
        assertEquals("1.5k", AddonsModel.formatCount(1_500))
        assertEquals("2.5M", AddonsModel.formatCount(2_500_000))
        assertEquals("12 B", AddonsModel.formatBytes(12))
        assertEquals("2 KB", AddonsModel.formatBytes(2_048))
        assertEquals("1.5 MB", AddonsModel.formatBytes(1_572_864))
    }

    @Test
    fun `nouns and source names follow the server`() {
        assertEquals("plugins", AddonsModel.noun("plugin", plural = true))
        assertEquals("mod", AddonsModel.noun("mod", plural = false))
        assertEquals("plugin", AddonsModel.noun(null, plural = false))
        assertEquals("Hangar", AddonsModel.sourceName("hangar"))
        assertEquals("Modrinth", AddonsModel.sourceName("modrinth"))
    }

    @Test
    fun `sort cycles through every order and wraps`() {
        var sort = "relevance"
        val seen = mutableListOf<String>()
        repeat(AddonsModel.SORTS.size) {
            sort = AddonsModel.nextSort(sort)
            seen += sort
        }
        assertEquals(listOf("downloads", "follows", "newest", "updated", "relevance"), seen)
        assertEquals("Sort: Downloads", AddonsModel.sortLabel("downloads"))
    }

    @Test
    fun `labels for tabs, filter and restart`() {
        assertEquals(listOf("Browse", "Installed"), AddonsModel.tabLabels(0))
        assertEquals(listOf("Browse", "Installed (3)"), AddonsModel.tabLabels(3))
        assertEquals("1.21.4 only", AddonsModel.versionFilterLabel(false, "1.21.4"))
        assertEquals("All versions", AddonsModel.versionFilterLabel(true, "1.21.4"))
        assertNull(AddonsModel.restartLabel(0))
        assertEquals("Restart to apply 1 change", AddonsModel.restartLabel(1))
        assertEquals("Restart to apply 2 changes", AddonsModel.restartLabel(2))
        assertEquals("Loads on restart", AddonsModel.pendingLabel("installed"))
        assertNull(AddonsModel.pendingLabel("other"))
        assertEquals("Game mechanics", AddonsModel.categoryLabel("game-mechanics"))
    }

    @Test
    fun `status caption says why installing is off, or what is listed`() {
        val search = searchResult(listOf(addonProject("a")), total = 1234)
        val installed =
            AddonInstalledView(entries = listOf(installedEntry("a.jar", update = "2.0"), installedEntry("b.jar")), loaded = true)
        val info = addonInfo()
        assertEquals(
            "Paper plugins for 1.21.4 on Modrinth - 1.2k found",
            AddonsModel.statusCaption(info, AddonsTab.BROWSE, search, installed, "modrinth", false),
        )
        assertEquals(
            "Paper plugins for any version on Hangar - 1.2k found",
            AddonsModel.statusCaption(info, AddonsTab.BROWSE, search, installed, "hangar", true),
        )
        assertEquals(
            "2 installed, 1 with updates",
            AddonsModel.statusCaption(info, AddonsTab.INSTALLED, search, installed, "modrinth", false),
        )
        assertTrue(
            AddonsModel
                .statusCaption(
                    addonInfo(canInstall = false),
                    AddonsTab.BROWSE,
                    search,
                    installed,
                    "modrinth",
                    false,
                ).startsWith("Browsing only"),
        )
        assertEquals(
            "Searching Modrinth...",
            AddonsModel.browseCaption(info, AddonSearchView(loading = true), "modrinth", false),
        )
        assertEquals("boom", AddonsModel.browseCaption(info, AddonSearchView(error = "boom"), "modrinth", false))
        assertEquals("Reading the mods folder...", AddonsModel.installedCaption(AddonInstalledView(), "mod"))
        assertEquals(
            "a notice",
            AddonsModel.statusCaption(
                info,
                AddonsTab.INSTALLED,
                search,
                AddonInstalledView(notice = "a notice", loaded = true),
                "modrinth",
                false,
            ),
        )
    }

    @Test
    fun `empty texts depend on loading, errors and the search`() {
        assertEquals("Searching...", AddonsModel.browseEmptyText(AddonSearchView(loading = true), "", "modrinth"))
        assertEquals("boom", AddonsModel.browseEmptyText(AddonSearchView(error = "boom"), "", "modrinth"))
        assertEquals("Nothing on Hangar matches \"abc\"", AddonsModel.browseEmptyText(AddonSearchView(), " abc ", "hangar"))
        assertEquals("Nothing found", AddonsModel.browseEmptyText(AddonSearchView(), "", "modrinth"))
        assertEquals("Reading the plugins folder...", AddonsModel.installedEmptyText(AddonInstalledView(), "", "plugin"))
        assertEquals("No mods installed yet", AddonsModel.installedEmptyText(AddonInstalledView(loaded = true), "", "mod"))
        assertEquals("No installed mods match \"x\"", AddonsModel.installedEmptyText(AddonInstalledView(loaded = true), "x", "mod"))
        val view = AddonVersionsView("r", addonProject("a", source = "hangar"), allVersions = true)
        assertEquals("Loading versions...", AddonsModel.versionsEmptyText(view.copy(loading = true), addonInfo()))
        assertEquals("No paper versions on Hangar", AddonsModel.versionsEmptyText(view, addonInfo()))
        assertEquals("Nothing for 1.21.4 yet; try Show all", AddonsModel.versionsEmptyText(view.copy(allVersions = false), addonInfo()))
        assertEquals("Versions for 1.21.4", AddonsModel.versionsTitle(view.copy(allVersions = false), addonInfo()))
        assertEquals("Only 1.21.4", AddonsModel.versionsToggleLabel(view, addonInfo()))
        assertEquals("Show all", AddonsModel.versionsToggleLabel(view.copy(allVersions = false), addonInfo()))
    }

    @Test
    fun `installed jars are filtered by name, file and title`() {
        val entries = listOf(installedEntry("WorldEdit-7.jar", "WorldEdit"), installedEntry("a.jar", "Plain", projectTitle = "Chunky"))
        assertEquals(2, AddonsModel.filterInstalled(entries, "  ").size)
        assertEquals(listOf("WorldEdit"), AddonsModel.filterInstalled(entries, "worldedit").map { it.name })
        assertEquals(listOf("Plain"), AddonsModel.filterInstalled(entries, "chunk").map { it.name })
        assertEquals(listOf("WorldEdit"), AddonsModel.filterInstalled(entries, "-7.jar").map { it.name })
        assertTrue(AddonsModel.filterInstalled(entries, "zzz").isEmpty())
    }

    @Test
    fun `installed subtitle says where the jar came from`() {
        assertEquals("a.jar  ·  Modrinth: a", AddonsModel.installedSubtitle(installedEntry("a.jar"), manySources = true))
        val unknown = installedEntry("b.jar", projectId = null, projectTitle = null)
        assertEquals("b.jar  ·  Not on Modrinth or Hangar", AddonsModel.installedSubtitle(unknown, manySources = true))
        assertEquals("b.jar  ·  Not from Modrinth", AddonsModel.installedSubtitle(unknown, manySources = false))
        assertEquals("Update to 2.0", AddonsModel.updateLabel("2.0"))
        assertEquals("Update to 1.2.3.4.5…", AddonsModel.updateLabel("1.2.3.4.5.6.7.8"))
    }

    @Test
    fun `row texts`() {
        assertEquals("by me  1.5k downloads", AddonsModel.projectByline("me", 1_500))
        assertEquals("12 downloads", AddonsModel.projectByline("", 12))
        assertEquals("by me  ·  1.5k downloads  ·  3 followers", AddonsModel.detailByline("me", 1_500, 3))
        assertEquals("2025-01-02  ·  1.21.4  ·  2 KB", AddonsModel.versionDetails(addonVersion("1")))
        assertEquals("M", AddonsModel.tileLetter("  My plugin"))
        assertEquals("?", AddonsModel.tileLetter("---"))
        assertEquals("Beta", AddonsModel.channelLabel("beta"))
    }

    @Test
    fun `search waits for typing to rest`() {
        assertFalse(AddonsModel.shouldSearchAfterTyping("abc", "abc", 0, 10_000))
        assertFalse(AddonsModel.shouldSearchAfterTyping(" abc ", "abc", 0, 10_000))
        assertFalse(AddonsModel.shouldSearchAfterTyping("abc", "", 1_000, 1_100))
        assertTrue(AddonsModel.shouldSearchAfterTyping("abc", "", 1_000, 1_350))
    }

    @Test
    fun `gallery strip fits thumbnails and clamps its offset`() {
        assertFalse(AddonsModel.galleryHasArrows(5, 520))
        assertTrue(AddonsModel.galleryHasArrows(6, 520))
        assertEquals(5, AddonsModel.galleryVisible(520, arrows = false))
        assertEquals(4, AddonsModel.galleryVisible(520, arrows = true))
        assertEquals(1, AddonsModel.galleryVisible(10, arrows = true))
        assertEquals(2, AddonsModel.clampGalleryOffset(9, 6, 4))
        assertEquals(0, AddonsModel.clampGalleryOffset(-1, 6, 4))
        assertEquals(0, AddonsModel.clampGalleryOffset(3, 2, 4))
        assertEquals(1, AddonsModel.stepGallery(0, 1, 3))
        assertEquals(2, AddonsModel.stepGallery(0, -1, 3))
        assertEquals(0, AddonsModel.stepGallery(2, 1, 3))
    }

    @Test
    fun `gallery needs room and the large image sits on a sixteen pixel grid`() {
        assertFalse(AddonsModel.galleryFits(274, 9))
        assertTrue(AddonsModel.galleryFits(275, 9))
        val (w, h) = AddonsModel.lightboxSize(500, 300, 9)
        assertEquals(0, w % 16)
        assertEquals(0, h % 16)
        assertEquals(Pair(16, 16), AddonsModel.lightboxSize(10, 10, 9))
        val image =
            dev.ilgax.venus.protocol
                .AddonGalleryImagePacket("u", "Title")
        assertEquals("Title  ·  2 / 5", AddonsModel.lightboxCaption(image, 1, 5))
        assertEquals("1 / 1", AddonsModel.lightboxCaption(image.copy(title = ""), 0, 1))
    }

    @Test
    fun `description wraps at spaces and keeps three lines`() {
        val width: (String) -> Int = { it.length * 6 }
        assertEquals(listOf(""), AddonsModel.wrap("", 60, width = width))
        assertEquals(listOf("aaa bbb", "ccc"), AddonsModel.wrap("aaa bbb ccc", 48, width = width))
        assertEquals(3, AddonsModel.wrap("a b c d e f g h", 6, width = width).size)
        assertEquals(listOf("averyveryverylongword"), AddonsModel.wrap("averyveryverylongword", 30, width = width))
        assertEquals(listOf("a", "b"), AddonsModel.wrap("a b c d", 6, 2, width))
    }
}
