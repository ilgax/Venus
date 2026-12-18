package dev.ilgax.venus.client.ui.profile

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PanelPlacesTest {
    private val file = createTempDirectory("venus-places").resolve(PanelPlaces.FILE_NAME).toFile()

    @Test
    fun `places are kept per server and read back from disk`() {
        val places = PanelPlaces(file)
        places.remember("Play.Example.org") { it.copy(page = "files") }
        places.remember("play.example.org:25565") { it.copy(width = 0.5f) }

        assertEquals(PanelPlaces.Place("files", 0.5f), PanelPlaces(file).of("play.example.org"))
        assertNull(PanelPlaces(file).of("other.example.org"))
        assertNull(PanelPlaces(file).of(null))
    }

    @Test
    fun `a broken file or a wild size does no harm`() {
        file.writeText("{ nope")
        assertNull(PanelPlaces(file).of("a"))
        file.writeText("""{"servers":{"a:25565":{"page":"files","width":9.0,"height":0.0}}}""")
        assertEquals(PanelPlaces.Place("files", 1f, PanelPlaces.MIN_SHARE), PanelPlaces(file).of("a"))
    }

    @Test
    fun `the servers used longest ago are forgotten first`() {
        val places = PanelPlaces(file)
        repeat(PanelPlaces.MAX_SERVERS) { i -> places.remember("s$i") { it.copy(page = "files") } }
        places.remember("s0") { it.copy(page = "players") }
        places.remember("new") { it.copy(page = "files") }
        assertNull(places.of("s1"))
        assertEquals("players", places.of("s0")?.page)
    }
}
