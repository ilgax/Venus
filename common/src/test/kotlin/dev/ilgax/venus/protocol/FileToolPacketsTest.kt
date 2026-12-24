package dev.ilgax.venus.protocol

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FileToolPacketsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `a task start survives the wire`() {
        val packet =
            FileTaskStartPacket(
                "file_task_start",
                "id",
                FILE_TASK_COPY,
                "files",
                listOf("a", "b"),
                "other",
                "into",
                mapOf("a" to FILE_CONFLICT_SKIP),
                FILE_CONFLICT_KEEP_BOTH,
            )
        val text = json.encodeToString(FileTaskStartPacket.serializer(), packet)

        assertTrue("\"destination_root_id\":\"other\"" in text)
        assertEquals(packet, json.decodeFromString(FileTaskStartPacket.serializer(), text))
    }

    @Test
    fun `progress and search results survive the wire`() {
        val task = FileTaskPacket("file_task", "id", "conflicts", conflicts = listOf("a"), errors = listOf("x"), failed = 1)
        val result = FileSearchResultPacket("file_search_result", "id", listOf(FileSearchHit("a", "file", 3, "text")), true, "time", 4)

        assertEquals(task, json.decodeFromString(FileTaskPacket.serializer(), json.encodeToString(FileTaskPacket.serializer(), task)))
        assertEquals(
            result,
            json.decodeFromString(
                FileSearchResultPacket.serializer(),
                json.encodeToString(FileSearchResultPacket.serializer(), result),
            ),
        )
    }

    @Test
    fun `oversized requests are refused`() {
        assertFailsWith<IllegalArgumentException> { FileTaskStartPacket("file_task_start", "id", "copy", "files", emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            FileTaskStartPacket("file_task_start", "id", "copy", "files", List(MAX_FILE_TASK_PATHS + 1) { "$it" })
        }
        assertFailsWith<IllegalArgumentException> { FileSearchPacket("file_search", "id", "files", query = "", mode = "names") }
        assertFailsWith<IllegalArgumentException> {
            FileSearchPacket("file_search", "id", "files", query = "x".repeat(MAX_FILE_SEARCH_QUERY + 1), mode = "names")
        }
    }
}
