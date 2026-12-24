package dev.ilgax.venus.auth

import dev.ilgax.venus.backend.BackendLogger
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyInfoStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_000L
    private val logger = mockk<BackendLogger>(relaxed = true)

    private fun store() = KeyInfoStore(folder.root.toPath().resolve("info.json"), logger, { now }, Executor { it.run() })

    @Test
    fun `approval and last use survive a restart`() {
        val first = store()
        first.approved("SHA256:a", "console")
        now = 2_000
        first.used("SHA256:a")
        first.used("SHA256:old")

        val again = store()
        assertEquals(KeyInfo(1_000, "console", 2_000), again.get("SHA256:a"))
        // A key approved before Venus kept this has only what has happened since.
        assertEquals(KeyInfo(lastUsed = 2_000), again.get("SHA256:old"))
        assertNull(again.get("SHA256:never"))
    }

    @Test
    fun `a forgotten key is gone and a broken file is ignored`() {
        val first = store()
        first.used("SHA256:a")
        first.forget("SHA256:a")
        assertNull(store().get("SHA256:a"))

        folder.root.resolve("info.json").writeText("not json")
        assertNull(store().get("SHA256:a"))
    }
}
