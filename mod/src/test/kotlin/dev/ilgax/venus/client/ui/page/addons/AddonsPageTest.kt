package dev.ilgax.venus.client.ui.page.addons

import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.dropdown
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.ImageFit
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.ADDON_SOURCE_MODRINTH
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.state.AddonInstalledView
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AddonsPageTest {
    private val made = mutableListOf<AddonsHarness>()

    private fun harness(
        info: dev.ilgax.venus.protocol.AddonInfoPacket? = addonInfo(),
        width: Int = 560,
        height: Int = 340,
        active: Boolean = true,
    ) = AddonsHarness(info, width, height, active).also { made += it }

    @AfterTest
    fun tearDown() = made.forEach(AddonsHarness::dispose)

    private fun hits(count: Int) = (1..count).map { addonProject("p$it") }

    private fun CanvasNode.isThumb() = bounds.width == AddonsModel.GALLERY_W && bounds.height == AddonsModel.GALLERY_H

    private fun AddonsHarness.thumbs() = all().filterIsInstance<CanvasNode>().filter { it.isThumb() }.toList()

    private fun gallery(count: Int) = (1..count).map { AddonGalleryImagePacket("https://cdn.modrinth.com/img$it.png", "Shot $it") }

    /** Opens project p1 from a browse list of two and answers its versions. */
    private fun AddonsHarness.openDetail(
        gallery: List<AddonGalleryImagePacket> = emptyList(),
        versions: List<dev.ilgax.venus.protocol.AddonVersionPacket> = listOf(addonVersion("a"), addonVersion("b", channel = "beta")),
    ) {
        answerSearch(hits(2))
        click(rows()[0])
        answerVersions(versions, gallery)
    }

    // ---- Requests and states ----

    @Test
    fun `an active session asks for the info once and then runs the first search`() {
        val h = harness()
        assertEquals(1, h.infoRequests.size)
        assertEquals(listOf(SearchCall("", "relevance", false, ADDON_SOURCE_MODRINTH, false)), h.searches)
        h.state.onEnter()
        h.frame()
        assertEquals(1, h.infoRequests.size)
        assertEquals(1, h.searches.size)
        assertEquals(AddonsView.LIST, h.state.view)
    }

    @Test
    fun `without a session nothing is requested`() {
        val h = harness(info = null, active = false)
        assertEquals(AddonsView.INACTIVE, h.state.view)
        assertEquals(0, h.infoRequests.size)
        assertTrue(h.searches.isEmpty())
        val canvas = ImageRecorder()
        h.draw(canvas)
        assertEquals(emptyList<String>(), canvas.empties)
        assertNull(h.field(AddonsFields.SEARCH_MODRINTH))
    }

    @Test
    fun `losing the session asks for the info again when it returns`() {
        val h = harness()
        h.session.active = false
        h.frame()
        assertEquals(AddonsView.LIST, h.state.view)
        h.session.active = true
        h.frame()
        assertEquals(2, h.infoRequests.size)
    }

    @Test
    fun `waiting for the info shows loading, then an error or the too-old notice`() {
        val h = harness(info = null)
        assertEquals(AddonsView.LOADING, h.state.view)
        val loading = ImageRecorder().also { h.draw(it) }
        assertEquals(emptyList<String>(), loading.empties, "loading shows a skeleton, not a message")

        h.advance(6_500)
        assertEquals(AddonsView.UNSUPPORTED, h.state.view)
        val old = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("This server's Venus doesn't have this page"), old.empties)

        h.session.infoError = "Server said no"
        h.frame()
        assertEquals(AddonsView.ERROR, h.state.view)
        val failed = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("Server said no"), failed.empties)

        h.session.info = addonInfo()
        h.frame()
        assertEquals(AddonsView.LIST, h.state.view)
        assertEquals(1, h.searches.size)
    }

    // ---- Browse ----

    @Test
    fun `browse lists the results with an install button each`() {
        val h = harness()
        assertEquals(0, h.rows().size)
        h.answerSearch(listOf(addonProject("a"), addonProject("b", installed = true), addonProject("c")))
        assertEquals(3, h.rows().size)
        assertTrue(h.rowTexts()[0].contains("Project a"))
        assertTrue(h.rowTexts()[0].contains("by author  1.5k downloads"))
        assertEquals(2, h.buttons("Install").size)
        assertNotNull(h.all().dropdown("Sort: Relevance"))
        assertNotNull(h.all().dropdown("1.21.4 only"))
        assertFalse(h.hasButton("Refresh"))
        assertTrue(h.hasText("Paper plugins for 1.21.4 on Modrinth - 3 found"))
    }

    @Test
    fun `empty and failed searches say so`() {
        val h = harness()
        val loading = ImageRecorder().also { h.draw(it) }
        assertEquals(emptyList<String>(), loading.empties, "searching shows a skeleton")
        h.answerSearch(emptyList())
        val none = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("Nothing found"), none.empties)
        h.session.search = h.session.search.copy(error = "Modrinth is down")
        h.frame()
        val failed = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("Modrinth is down"), failed.empties)
        assertTrue(h.hasText("Modrinth is down"))
    }

    @Test
    fun `typing searches once it rests`() {
        val h = harness()
        h.answerSearch(hits(2))
        h.type(AddonsFields.SEARCH_MODRINTH, "world")
        assertEquals("world", h.state.query)
        h.advance(100)
        assertEquals(1, h.searches.size)
        h.advance(300)
        assertEquals(2, h.searches.size)
        assertEquals(SearchCall("world", "relevance", false, ADDON_SOURCE_MODRINTH, false), h.searches.last())
        // The results now answer "world", so resting longer sends nothing more.
        h.advance(2_000)
        assertEquals(2, h.searches.size)
        h.answerSearch(emptyList())
        val none = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("Nothing on Modrinth matches \"world\""), none.empties)
    }

    @Test
    fun `sort and version menus search again`() {
        val h = harness()
        h.answerSearch(hits(2))
        h.choose("Sort: Relevance", 1)
        assertEquals(SearchCall("", "downloads", false, ADDON_SOURCE_MODRINTH, false), h.searches.last())
        assertNotNull(h.all().dropdown("Sort: Downloads"))
        h.answerSearch(hits(2))
        h.choose("1.21.4 only", 1)
        assertEquals(SearchCall("", "downloads", true, ADDON_SOURCE_MODRINTH, false), h.searches.last())
        assertNotNull(h.all().dropdown("All versions"))
        h.answerSearch(hits(2))
        // For other Minecraft versions the page opens the project instead of installing straight away.
        assertEquals(0, h.buttons("Install").size)
        assertEquals(2, h.buttons("View").size)
        h.click(h.buttons("View")[1])
        assertEquals("p2" to true, h.versionRequests.last())
    }

    @Test
    fun `the end of the results asks for the next page`() {
        val h = harness()
        h.answerSearch(hits(20), nextOffset = 20, total = 45)
        assertEquals(1, h.searches.size)
        h.frame()
        assertEquals(1, h.searches.size)
        h.state.list.scrollTo(h.state.list.maxScroll)
        h.frame()
        assertEquals(SearchCall("", "relevance", false, ADDON_SOURCE_MODRINTH, true), h.searches.last())
        assertEquals(2, h.searches.size)
        // While the page loads, reaching the end again asks for nothing.
        h.frame()
        assertEquals(2, h.searches.size)
        h.answerSearch(hits(40), nextOffset = null, total = 40)
        h.state.list.scrollTo(h.state.list.maxScroll)
        h.frame()
        assertEquals(2, h.searches.size)
    }

    @Test
    fun `a failed page is not asked for again`() {
        val h = harness()
        h.answerSearch(hits(20), nextOffset = 20, total = 45)
        h.session.search = h.session.search.copy(error = "boom")
        h.state.list.scrollTo(h.state.list.maxScroll)
        h.frame()
        assertEquals(1, h.searches.size)
    }

    // ---- Paper and Fabric ----

    @Test
    fun `paper offers modrinth and hangar and searches the chosen one`() {
        val h = harness()
        h.answerSearch(hits(1))
        assertNotNull(h.field(AddonsFields.SEARCH_MODRINTH))
        assertNull(h.field(AddonsFields.SEARCH_HANGAR))
        assertTrue(h.all().filterIsInstance<CanvasNode>().any { it.layoutKey == listOf("Modrinth", "Hangar") })
        h.state.updateQuery("tab")
        h.state.switchSource(ADDON_SOURCE_HANGAR)
        h.frame()
        assertEquals(SearchCall("tab", "relevance", false, ADDON_SOURCE_HANGAR, false), h.searches.last())
        assertNotNull(h.field(AddonsFields.SEARCH_HANGAR))
        assertNull(h.field(AddonsFields.SEARCH_MODRINTH))
        assertEquals("tab", h.field(AddonsFields.SEARCH_HANGAR)!!.value)
        assertTrue(h.hasText("Paper plugins for 1.21.4 on Hangar - 0 found") || h.hasText("Searching Hangar..."))
    }

    @Test
    fun `fabric has only modrinth and calls things mods`() {
        val h = harness(addonInfo(kind = "mod", sources = listOf(ADDON_SOURCE_MODRINTH)))
        h.answerSearch(hits(1))
        assertFalse(h.all().filterIsInstance<CanvasNode>().any { it.layoutKey == listOf("Modrinth", "Hangar") })
        assertTrue(h.hasText("Fabric mods for 1.21.4 on Modrinth - 1 found"))
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(emptyList())
        val none = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("No mods installed yet"), none.empties)
    }

    @Test
    fun `a hangar project installs from hangar`() {
        val h = harness()
        h.answerSearch(listOf(addonProject("tab", source = ADDON_SOURCE_HANGAR)))
        h.click(h.buttons("Install")[0])
        assertEquals(ActionCall("install", "tab", null, null, ADDON_SOURCE_HANGAR), h.actions.single())
    }

    @Test
    fun `a browse-only server shows view instead of install and says why`() {
        val h = harness(addonInfo(canInstall = false))
        h.answerSearch(hits(2))
        assertEquals(0, h.buttons("Install").size)
        assertEquals(2, h.buttons("View").size)
        assertTrue(h.texts().any { it.startsWith("Browsing only") })
    }

    // ---- Install from Browse ----

    @Test
    fun `installing sends the request, blocks other actions, then toasts and marks the project`() {
        val h = harness()
        h.answerSearch(hits(2))
        h.click(h.buttons("Install")[1])
        assertEquals(ActionCall("install", "p2", null, null, ADDON_SOURCE_MODRINTH), h.actions.single())
        assertEquals("action-1", h.state.pendingRequestId)
        assertEquals("install:p2", h.state.pendingKey)
        assertTrue(h.hasButton("..."))
        // Another action cannot start while one is running.
        h.click(h.buttons("Install")[0])
        assertEquals(1, h.actions.size)
        assertEquals(AddonsView.LIST, h.state.view)

        val before = h.installedRequests.size
        h.session.actionResult = AddonActionResultPacket("addon_action_result", "action-1", "install", true, "Installed p2", 1)
        h.session.pendingChanges = 1
        h.frame()
        assertNull(h.state.pendingRequestId)
        assertEquals(Triple(ToastKind.SUCCESS, "Restart to apply", "Installed p2"), h.toasts.single())
        assertEquals(listOf("p2"), h.session.marked)
        assertEquals(before + 1, h.installedRequests.size)
        assertEquals(false, h.installedRequests.last())
        assertTrue(
            h.state.search.hits
                .single { it.projectId == "p2" }
                .installed,
        )
        assertEquals(1, h.buttons("Install").size)
        assertEquals(1, h.state.pendingChanges)
    }

    @Test
    fun `a refused install toasts the reason and frees the buttons`() {
        val h = harness()
        h.answerSearch(hits(2))
        h.click(h.buttons("Install")[0])
        h.session.actionResult = AddonActionResultPacket("addon_action_result", "action-1", "install", false, "Disk full", 0)
        h.frame()
        assertEquals(Triple(ToastKind.DANGER, "Couldn't install", "Disk full"), h.toasts.single())
        assertTrue(h.session.marked.isEmpty())
        assertNull(h.state.pendingKey)
        assertEquals(2, h.buttons("Install").size)
    }

    @Test
    fun `an answer to another request is ignored`() {
        val h = harness()
        h.answerSearch(hits(1))
        h.click(h.buttons("Install")[0])
        h.session.actionResult = AddonActionResultPacket("addon_action_result", "other", "install", true, "x", 0)
        h.frame()
        assertTrue(h.toasts.isEmpty())
        assertEquals("action-1", h.state.pendingRequestId)
    }

    @Test
    fun `a request that was not sent leaves nothing pending`() {
        val h = harness()
        h.actionId = { "" }
        h.answerSearch(hits(1))
        h.click(h.buttons("Install")[0])
        assertEquals(1, h.actions.size)
        assertNull(h.state.pendingRequestId)
        assertNull(h.state.pendingKey)
    }

    // ---- Installed ----

    @Test
    fun `switching to installed asks for the jars once and lists them`() {
        val h = harness()
        h.answerSearch(hits(1))
        h.draw(RecordingCanvas())
        // Clicking the second segment of the tab control.
        val tabs = h.all().filterIsInstance<CanvasNode>().first { it.layoutKey == listOf("Browse", "Installed") }
        h.host.input.mouseClicked((tabs.bounds.right - 6).toDouble(), tabs.bounds.centerY.toDouble(), 0)
        h.frame()
        assertEquals(AddonsTab.INSTALLED, h.state.tab)
        assertEquals(listOf(false), h.installedRequests)
        h.frame()
        assertEquals(1, h.installedRequests.size)
        assertTrue(h.hasButton("Refresh"))
        assertNull(h.all().dropdown("Sort: Relevance"))

        val reading = ImageRecorder().also { h.draw(it) }
        assertEquals(emptyList<String>(), reading.empties, "reading shows a skeleton")

        h.answerInstalled(
            listOf(installedEntry("a.jar", "Alpha", update = "2.0"), installedEntry("b.jar", "Beta"), installedEntry("c.jar", "Gamma")),
        )
        assertEquals(3, h.rows().size)
        assertTrue(h.rowTexts()[0].contains("Alpha"))
        assertTrue(h.rowTexts()[0].contains("a.jar  ·  Modrinth: Alpha"))
        assertTrue(h.hasButton("Update to 2.0"))
        assertEquals(1, h.buttons("Update to 2.0").size)
        assertEquals(3, h.buttons("Remove").size)
        assertTrue(h.hasText("3 installed, 1 with updates"))
        assertTrue(h.all().filterIsInstance<CanvasNode>().any { it.layoutKey == listOf("Browse", "Installed (3)") })
    }

    @Test
    fun `the installed list filters by the search box`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", "Alpha"), installedEntry("b.jar", "Beta")))
        h.type(AddonsFields.SEARCH_INSTALLED, "bet")
        assertEquals(1, h.rows().size)
        h.type(AddonsFields.SEARCH_INSTALLED, "nope")
        val none = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("No installed plugins match \"nope\""), none.empties)
        // Typing on Installed does not search Browse.
        h.advance(1_000)
        assertEquals(1, h.searches.size)
    }

    @Test
    fun `refresh asks the server to read the jars again`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar")))
        h.click("Refresh")
        assertEquals(true, h.installedRequests.last())
    }

    @Test
    fun `update sends the request without asking`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", "Alpha", update = "2.0")))
        h.click("Update to 2.0")
        assertEquals(ActionCall("update", "p-Alpha", null, "a.jar", ADDON_SOURCE_MODRINTH), h.actions.single())
        assertTrue(h.confirms.isEmpty())
        assertTrue(h.hasButton("..."))
    }

    @Test
    fun `remove asks first and only sends once confirmed`() {
        val h = harness()
        var confirmed: (() -> Unit)? = null
        h.confirmHook = { confirmed = it }
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", "Alpha")))
        h.click("Remove")
        assertEquals(listOf("Remove Alpha?"), h.confirms)
        assertTrue(h.actions.isEmpty())
        confirmed!!.invoke()
        assertEquals(ActionCall("remove", "p-Alpha", null, "a.jar", ADDON_SOURCE_MODRINTH), h.actions.single())
    }

    @Test
    fun `the row menu's Remove asks like the button does`() {
        val h = harness()
        var confirmed: (() -> Unit)? = null
        h.confirmHook = { confirmed = it }
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", "Alpha")))
        h.chooseInMenu(0, "Remove")
        assertEquals(listOf("Remove Alpha?"), h.confirms)
        confirmed!!.invoke()
        assertEquals(ActionCall("remove", "p-Alpha", null, "a.jar", ADDON_SOURCE_MODRINTH), h.actions.single())
    }

    @Test
    fun `protected jars and browse-only servers cannot be changed`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("venus.jar", "Venus", protected = true, update = "2.0")))
        h.click("Remove")
        h.click("Update to 2.0")
        assertTrue(h.confirms.isEmpty())
        assertEquals(1, h.actions.size)

        val locked = harness(addonInfo(canInstall = false))
        locked.state.switchTab(AddonsTab.INSTALLED)
        locked.answerInstalled(listOf(installedEntry("a.jar")))
        locked.click("Remove")
        assertTrue(locked.confirms.isEmpty())
        assertTrue(locked.actions.isEmpty())
    }

    @Test
    fun `an installed notice replaces the caption`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar")), notice = "Modrinth could not be reached")
        assertTrue(h.hasText("Modrinth could not be reached"))
    }

    @Test
    fun `pending changes show a restart chip and pending jars a label`() {
        val h = harness()
        h.session.pendingChanges = 2
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", pending = "installed")))
        val canvas = ImageRecorder().also { h.draw(it) }
        assertEquals(2, h.state.pendingChanges)
        assertTrue(canvas.calls.isNotEmpty())
        assertEquals("2 changes apply after a restart", AddonsModel.restartLabel(h.state.pendingChanges))
    }

    // ---- Detail ----

    @Test
    fun `opening a project asks for its versions and back returns to the list`() {
        val h = harness()
        h.answerSearch(hits(2))
        h.click(h.rows()[1])
        assertEquals("p2" to false, h.versionRequests.single())
        assertEquals(AddonsView.DETAIL, h.state.view)
        assertTrue(h.hasButton("Back"))
        assertNull(h.field(AddonsFields.SEARCH_MODRINTH))
        val loading = ImageRecorder().also { h.draw(it) }
        assertEquals(emptyList<String>(), loading.empties, "versions load behind a skeleton")
        assertTrue(h.hasText("by author  ·  1.5k downloads  ·  20 followers"))

        h.click("Back")
        assertEquals(1, h.session.closed)
        assertEquals(AddonsView.LIST, h.state.view)
        assertNotNull(h.field(AddonsFields.SEARCH_MODRINTH))
        assertEquals(2, h.rows().size)
    }

    @Test
    fun `versions list their numbers, channels and an install button`() {
        val h = harness()
        h.openDetail()
        assertEquals(2, h.rows().size)
        assertTrue(h.rowTexts()[0].startsWith("1.a"))
        assertTrue(h.rowTexts()[0].contains("2025-01-02  ·  1.21.4  ·  2 KB"))
        assertTrue(h.hasText("Versions for 1.21.4") || h.state.versions?.allVersions == false)
        assertEquals(2, h.buttons("Install").size)
        h.click(h.buttons("Install")[1])
        assertEquals(ActionCall("install", "p1", "b", null, ADDON_SOURCE_MODRINTH), h.actions.single())
    }

    @Test
    fun `a project that is installed cannot be installed again from its versions`() {
        val h = harness()
        h.openDetail()
        h.session.markInstalled("p1")
        h.frame()
        h.click(h.buttons("Install")[0])
        assertTrue(h.actions.isEmpty())
    }

    @Test
    fun `the version menu asks for every version again`() {
        val h = harness()
        h.openDetail()
        h.choose("1.21.4 only", 1)
        assertEquals("p1" to true, h.versionRequests.last())
        h.answerVersions(emptyList())
        val none = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("No paper versions on Modrinth"), none.empties)
        h.choose("All versions", 0)
        assertEquals("p1" to false, h.versionRequests.last())
    }

    @Test
    fun `a failed version request shows its error`() {
        val h = harness()
        h.answerSearch(hits(1))
        h.click(h.rows()[0])
        h.session.versions = h.session.versions!!.copy(loading = false, error = "Modrinth said 500")
        h.frame()
        val failed = ImageRecorder().also { h.draw(it) }
        assertEquals(listOf("Modrinth said 500"), failed.empties)
    }

    @Test
    fun `a version hosted elsewhere shows the host instead of an install button`() {
        val h = harness()
        h.answerSearch(listOf(addonProject("tab", source = ADDON_SOURCE_HANGAR)))
        h.click(h.rows()[0])
        h.answerVersions(listOf(addonVersion("a", externalHost = "github.com"), addonVersion("b")))
        assertTrue(h.hasText("On github.com"))
        assertEquals(1, h.buttons("Install").size)
        h.click(h.buttons("Install")[0])
        assertEquals(ActionCall("install", "tab", "b", null, ADDON_SOURCE_HANGAR), h.actions.single())
    }

    // ---- Gallery ----

    @Test
    fun `the gallery shows a thumbnail each and opens the large image`() {
        val h = harness()
        h.openDetail(gallery(3))
        assertEquals(3, h.thumbs().size)
        assertFalse(h.hasButton("<"))
        h.click(h.thumbs()[1])
        assertEquals(1, h.state.lightbox)
        assertTrue(h.hasButton("Close"))

        val canvas = ImageRecorder()
        h.draw(canvas)
        assertTrue(canvas.fits.contains(ImageFit.Contain))
        assertTrue(canvas.images.contains("https://cdn.modrinth.com/img2.png"))

        h.click("Close")
        assertNull(h.state.lightbox)
        assertFalse(h.hasButton("Close"))
    }

    @Test
    fun `the large image steps and wraps, and a click on it closes it`() {
        val h = harness()
        h.openDetail(gallery(3))
        h.click(h.thumbs()[0])
        h.click("<")
        assertEquals(2, h.state.lightbox)
        h.click(">")
        assertEquals(0, h.state.lightbox)
        h.click(">")
        assertEquals(1, h.state.lightbox)
        // Away from the buttons the scrim takes the click.
        h.host.input.mouseClicked(h.width / 2.0, 20.0, 0)
        h.frame()
        assertNull(h.state.lightbox)
    }

    @Test
    fun `a single image has no arrows`() {
        val h = harness()
        h.openDetail(gallery(1))
        h.click(h.thumbs()[0])
        assertEquals(0, h.state.lightbox)
        assertFalse(h.hasButton("<"))
        assertFalse(h.hasButton(">"))
    }

    @Test
    fun `a long gallery scrolls with arrows`() {
        val h = harness(width = 400, height = 400)
        h.openDetail(gallery(8))
        assertTrue(h.hasButton("<"))
        val first = h.thumbs().size
        assertTrue(first in 1..7)
        h.click(">")
        assertEquals(1, h.state.galleryOffset)
        h.click("<")
        assertEquals(0, h.state.galleryOffset)
        repeat(10) { h.click(">") }
        assertEquals(8 - first, h.state.galleryOffset)
        assertEquals(first, h.thumbs().size)
    }

    @Test
    fun `a short window drops the gallery strip`() {
        val h = harness(height = 220)
        h.openDetail(gallery(3))
        assertEquals(0, h.thumbs().size)
        val tall = harness(height = 420)
        tall.openDetail(gallery(3))
        assertEquals(3, tall.thumbs().size)
    }

    @Test
    fun `opening another project resets the gallery`() {
        val h = harness()
        h.openDetail(gallery(3))
        h.click(h.thumbs()[2])
        h.click("Back")
        h.click(h.rows()[1])
        assertNull(h.state.lightbox)
        assertEquals(0, h.state.galleryOffset)
    }

    // ---- Images ----

    @Test
    fun `icons ask the canvas for the image and fall back to a lettered tile`() {
        val url = "https://cdn.modrinth.com/icon.png"
        val h = harness()
        h.answerSearch(listOf(addonProject("a", title = "Alpha", iconUrl = url), addonProject("b", title = "Beta")))

        val loading = ImageRecorder()
        h.draw(loading)
        assertTrue(loading.images.contains(url))
        assertTrue(loading.calls.any { it.startsWith("text 'A' ") })
        assertTrue(loading.calls.any { it.startsWith("text 'B' ") })

        val ready = ImageRecorder(ready = setOf(url))
        h.draw(ready)
        assertFalse(ready.calls.any { it.startsWith("text 'A' ") })
        assertTrue(ready.calls.any { it.startsWith("text 'B' ") })
    }

    @Test
    fun `a canvas that cannot draw images shows the placeholder`() {
        val h = harness()
        h.answerSearch(listOf(addonProject("a", title = "Alpha", iconUrl = "https://cdn.modrinth.com/x.png")))
        val plain = RecordingCanvas()
        h.draw(plain)
        assertTrue(plain.calls.any { it.startsWith("text 'A' ") })
    }

    @Test
    fun `installed rows draw their icons too`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(
            listOf(installedEntry("a.jar", "Alpha").copy(iconUrl = "https://cdn.modrinth.com/a.png"), installedEntry("b.jar", "Beta")),
        )
        val canvas = ImageRecorder()
        h.draw(canvas)
        assertTrue(canvas.images.contains("https://cdn.modrinth.com/a.png"))
        assertTrue(canvas.images.contains(null))
    }

    // ---- Snapshot ----

    @Test
    fun `the snapshot copies the page's state`() {
        val h = harness()
        h.state.updateQuery("x")
        h.state.pickSort("downloads")
        val snap = h.state.snapshot()
        assertEquals("x", snap.query)
        assertEquals("downloads", snap.sort)
        assertEquals(AddonsView.LIST, snap.view)
        assertEquals(AddonsTab.BROWSE, snap.tab)
        assertTrue(snap.requestedInfo)
        assertNull(snap.lightbox)
        assertEquals(AddonInstalledView(), h.session.installed)
    }

    @Test
    fun `the updates header ends where the update buttons do`() {
        val h = harness()
        h.state.switchTab(AddonsTab.INSTALLED)
        h.answerInstalled(listOf(installedEntry("a.jar", update = "2.0")))
        h.frame()
        assertEquals(h.button("Update to 2.0").bounds.right, h.button("Updates").bounds.right - Space.SM)
    }
}
