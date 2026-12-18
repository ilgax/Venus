package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.CommandCompletePacket
import dev.ilgax.venus.protocol.CommandCompletionsPacket
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class BackendCommandCompletionTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `Tab answers with the platform's completions, once each`() {
        val platform = mockk<BackendPlatform>(relaxed = true)
        val player = mockk<BackendPlayer>(relaxed = true)
        every { platform.completeCommand("gamemode cr") } returns listOf("gamemode creative", "gamemode creative", "gamemode crazy")
        val sent = slot<String>()
        every { platform.sendData(player, capture(sent)) } returns Unit

        BackendConsoleHandler(platform, json).complete(player, CommandCompletePacket("command_complete", "r1", "gamemode cr"))

        verify { platform.sendData(player, any()) }
        val answer = json.decodeFromString(CommandCompletionsPacket.serializer(), sent.captured)
        assertEquals("r1", answer.requestId)
        assertEquals(listOf("gamemode creative", "gamemode crazy"), answer.suggestions)
    }

    @Test
    fun `the route is known`() {
        assertEquals(BackendCommandRoute.COMMAND_COMPLETE, BackendCommandRoute.fromPacketType("command_complete"))
    }
}
