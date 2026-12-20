package dev.ilgax.venus.client.ui.page.events

import kotlin.test.Test
import kotlin.test.assertEquals

class RuleStateWordTest {
    @Test
    fun `a rule's state reads as a word as well as a colour`() {
        assertEquals("On", EventsModel.ruleStateWord(enabled = true, problem = null))
        assertEquals("Off", EventsModel.ruleStateWord(enabled = false, problem = null))
        assertEquals("Broken", EventsModel.ruleStateWord(enabled = true, problem = "no such world"))
    }
}
