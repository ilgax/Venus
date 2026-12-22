package dev.ilgax.venus.client.ui.page.events

import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.protocol.EVENT_ACTION_BROADCAST
import dev.ilgax.venus.protocol.EVENT_ACTION_CALL
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_ITEM
import dev.ilgax.venus.protocol.EVENT_ACTION_EACH_PLAYER
import dev.ilgax.venus.protocol.EVENT_ACTION_EFFECT
import dev.ilgax.venus.protocol.EVENT_ACTION_GIVE
import dev.ilgax.venus.protocol.EVENT_ACTION_IF
import dev.ilgax.venus.protocol.EVENT_ACTION_KICK
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_ADD
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_CLEAR
import dev.ilgax.venus.protocol.EVENT_ACTION_LIST_REMOVE
import dev.ilgax.venus.protocol.EVENT_ACTION_PROFILE
import dev.ilgax.venus.protocol.EVENT_ACTION_READ
import dev.ilgax.venus.protocol.EVENT_ACTION_REPEAT
import dev.ilgax.venus.protocol.EVENT_ACTION_SET
import dev.ilgax.venus.protocol.EVENT_ACTION_SOUND
import dev.ilgax.venus.protocol.EVENT_ACTION_STOP
import dev.ilgax.venus.protocol.EVENT_ACTION_TELEPORT
import dev.ilgax.venus.protocol.EVENT_ACTION_TELL
import dev.ilgax.venus.protocol.EVENT_ACTION_TITLE
import dev.ilgax.venus.protocol.EVENT_ACTION_UNTIL
import dev.ilgax.venus.protocol.EVENT_ACTION_WAIT
import dev.ilgax.venus.protocol.EVENT_CONDITION_CHANCE
import dev.ilgax.venus.protocol.EVENT_CONDITION_IN_LIST
import dev.ilgax.venus.protocol.EVENT_EXTRA_ACTION_KINDS
import dev.ilgax.venus.protocol.EVENT_EXTRA_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_PICK_NUMBER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_AREA_ENTER
import dev.ilgax.venus.protocol.EVENT_TRIGGER_BLOCK_BREAK
import dev.ilgax.venus.protocol.EVENT_TRIGGER_COMMAND
import dev.ilgax.venus.protocol.EVENT_TRIGGER_KINDS
import dev.ilgax.venus.protocol.EVENT_TRIGGER_VARIABLE_CHANGE
import dev.ilgax.venus.protocol.EVENT_TRIGGER_WEB_REQUEST
import dev.ilgax.venus.protocol.EventAction
import dev.ilgax.venus.protocol.EventArea
import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventCondition
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventTrigger
import dev.ilgax.venus.state.EventBlocksView
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the Events page does with a server that has event extras. */
class EventExtrasTest {
    private val made = mutableListOf<EventsHarness>()

    @AfterTest
    fun cleanUp() = made.forEach { it.dispose() }

    private val reward =
        EventBlockDef("reward", "Reward", listOf("item", "count"), listOf(give("{input.item}", "{input.count}")))

    private fun give(
        item: String,
        amount: String,
    ) = EventAction(EVENT_ACTION_GIVE, item, target = "{player}", amount = amount)

    private fun harness(
        vararg own: EventBlockDef = arrayOf(reward),
        width: Int = 560,
        height: Int = 340,
        limits: EventLimits = EventLimits(),
        web: Boolean = false,
    ) = EventsHarness(width, height).also {
        made += it
        it.extras(*own, limits = limits, web = web)
    }

    // ---- Round trips ----

    private val everyAction =
        listOf(
            give("bread[custom_name='x']", "{coins}"),
            EventAction(EVENT_ACTION_TELEPORT, "0 64 ~", target = "{player}"),
            EventAction(EVENT_ACTION_TITLE, "&6Hi", target = "Steve", extra = "there"),
            EventAction(EVENT_ACTION_SOUND, "entity.player.levelup", target = "{player}"),
            EventAction(EVENT_ACTION_EFFECT, "speed", target = "{player}", seconds = 30, amount = "2"),
            EventAction(EVENT_ACTION_EFFECT, "speed", target = "{player}", secondsValue = "{coins}", amount = "{who.level}"),
            EventAction(EVENT_ACTION_KICK, "bye", target = "{player}"),
            EventAction(EVENT_ACTION_READ, "data get entity {player} Health", variable = "health", pick = EVENT_PICK_NUMBER),
            EventAction(EVENT_ACTION_LIST_ADD, "{player}", variable = "winners"),
            EventAction(EVENT_ACTION_LIST_REMOVE, variable = "winners", amount = "{count(winners)}"),
            EventAction(EVENT_ACTION_LIST_CLEAR, variable = "winners"),
            EventAction(
                EVENT_ACTION_EACH_ITEM,
                variable = "winners",
                body = listOf(EventAction(EVENT_ACTION_BROADCAST, "{loop.index}. {loop.item}")),
            ),
            EventAction(EVENT_ACTION_CALL, block = "reward", inputs = mapOf("item" to "bread", "count" to "2", "old" to "x")),
            EventAction(EVENT_ACTION_WAIT, secondsValue = "{random(1, 5)}"),
            EventAction(EVENT_ACTION_WAIT, seconds = 5),
            EventAction(EVENT_ACTION_PROFILE, secondsValue = "{coins}", onlySpikes = true),
            EventAction(EVENT_ACTION_REPEAT, timesValue = "{count(winners)}", body = listOf(EventAction(EVENT_ACTION_STOP))),
            EventAction(
                EVENT_ACTION_IF,
                condition =
                    EventCondition(
                        EVENT_CONDITION_IN_LIST,
                        "{player}",
                        right = "winners",
                        more = listOf(EventCondition(EVENT_CONDITION_CHANCE, right = "{coins}")),
                    ),
                body = listOf(EventAction(EVENT_ACTION_STOP)),
            ),
        )

    @Test
    fun `every block is saved again as it was loaded`() {
        for (action in everyAction) {
            val result = EventBlocksModel.toActions(EventBlocksModel.toBlocks(listOf(action)))
            assertEquals(listOf(action), result.actions, action.kind)
        }
        assertTrue(everyAction.map { it.kind }.containsAll(EVENT_EXTRA_ACTION_KINDS))
        // Copies, which undo and the clipboard are made of, lose nothing either.
        val blocks = EventBlocksModel.toBlocks(everyAction)
        assertEquals(everyAction, EventBlocksModel.toActions(blocks.map { it.copy() }).actions)
        // A block of a kind this client doesn't know stays whole.
        val unknown = EventAction("teleport_all", "x", amount = "3", extra = "y")
        assertEquals(listOf(unknown), EventBlocksModel.toActions(EventBlocksModel.toBlocks(listOf(unknown))).actions)
    }

    private val triggers =
        listOf(
            EventTrigger("player_death"),
            EventTrigger("player_kill", text = "zombie"),
            EventTrigger(EVENT_TRIGGER_BLOCK_BREAK, text = "*_ore"),
            EventTrigger("block_place"),
            EventTrigger(EVENT_TRIGGER_AREA_ENTER, area = EventArea("the_nether", 5, 64, -3, -1, 70, 9)),
            EventTrigger("advancement", text = "story/"),
            EventTrigger(EVENT_TRIGGER_COMMAND, text = "home", opsOnly = true),
            EventTrigger(EVENT_TRIGGER_VARIABLE_CHANGE, text = "player.coins"),
            EventTrigger(EVENT_TRIGGER_WEB_REQUEST, text = "vote"),
        )

    @Test
    fun `every trigger opens in the form and saves as it was`() {
        assertEquals(EVENT_EXTRA_TRIGGER_KINDS.toSet(), triggers.map { it.kind }.toSet())
        for (trigger in triggers) {
            val h = harness()
            h.edit(eventRule("r", trigger = trigger))
            h.state.save()
            assertEquals(trigger, h.saves.single().trigger, trigger.kind)
            assertEquals(listOf(EventAction("command", "say hi")), h.saves.single().actions)
        }
    }

    @Test
    fun `an edit without changes keeps every block of a rule`() {
        val h = harness(limits = EventLimits(blocks = 256))
        h.edit(eventRule("r", actions = everyAction))
        h.state.save()
        assertEquals(everyAction, h.saves.single().actions)
    }

    // ---- Triggers ----

    @Test
    fun `only a server with extras offers the newer triggers`() {
        assertEquals(EVENT_TRIGGER_KINDS, EventsModel.triggerKinds(false))
        assertEquals((EVENT_TRIGGER_KINDS + EVENT_EXTRA_TRIGGER_KINDS).toSet(), EventsModel.triggerKinds(true).toSet())
    }

    @Test
    fun `a command trigger drops a typed slash and has an operators switch`() {
        val h = harness()
        h.newRule()
        h.state.pickTrigger(EVENT_TRIGGER_COMMAND)
        h.frame()
        h.type(EventsFields.TRIGGER, "/home")
        assertTrue(h.hasText("Operators only"))
        assertTrue(h.texts().joinToString(" ").contains("text other people typed"))
        h.state.toggleOpsOnly()
        h.type(EventsFields.NAME, "Home")
        h.state.save()
        assertEquals(EventTrigger(EVENT_TRIGGER_COMMAND, text = "home", opsOnly = true), h.saves.single().trigger)
    }

    @Test
    fun `the web request line says where to post, or that the web server is off`() {
        assertEquals("POST /hook/vote", EventsModel.webLine(true, "vote"))
        assertEquals("Off: set events.web in the server's config.yml", EventsModel.webLine(false, "vote"))
        val h = harness(web = true)
        h.newRule()
        h.state.pickTrigger(EVENT_TRIGGER_WEB_REQUEST)
        h.frame()
        h.type(EventsFields.TRIGGER, "vote")
        assertTrue(h.hasText("POST /hook/vote"))
    }

    @Test
    fun `an area takes typed corners and the player's position`() {
        for (width in listOf(560, 300)) {
            val h = harness(width = width)
            h.newRule()
            h.type(EventsFields.NAME, "Spawn")
            h.state.pickTrigger(EVENT_TRIGGER_AREA_ENTER)
            h.frame()
            h.state.save()
            assertEquals("Pick the area and its world.", h.toasts.last().message)

            h.position = PlayerPlace("overworld", 1, 64, -2)
            val label = if (h.hasButton("Here")) "Here" else "Use my position"
            h.click(h.buttons(label)[0])
            assertEquals("overworld", h.field(EventsFields.AREA_WORLD)!!.value)
            assertEquals("1 64 -2", h.field(EventsFields.AREA_FROM)!!.value)
            h.type(EventsFields.AREA_TO, "5,70")
            assertEquals(EventsModel.CORNER_PROBLEM, h.state.triggerProblem)
            h.type(EventsFields.AREA_TO, "5, 70, 9")
            assertNull(h.state.triggerProblem)
            h.state.save()
            assertEquals(
                EventArea("overworld", 1, 64, -2, 5, 70, 9),
                h.saves
                    .single()
                    .trigger.area,
            )
            for (field in h.fields()) assertTrue(field.bounds.right <= h.width, "${field.key} at $width")
        }
    }

    // ---- Palette ----

    @Test
    fun `the palette has the newer groups only with extras`() {
        val old = EventsHarness().also { made += it }
        old.newRule()
        assertFalse(old.hasText("▾ Player"))
        assertTrue(old.paletteNodes().none { it.layoutKey in EVENT_EXTRA_ACTION_KINDS })
        assertNull(old.field(EventsFields.SEARCH))
        assertFalse(old.hasText("My blocks"))

        val h = harness()
        h.newRule()
        assertTrue(h.hasText("▾ Player"))
        assertTrue(h.hasText("▾ Lists"))
        assertTrue(h.hasText("▾ My blocks"))
        val keys = h.paletteNodes().map { it.layoutKey as String }
        assertTrue("call:reward" in keys)
        assertTrue(keys.containsAll(EVENT_EXTRA_ACTION_KINDS - EVENT_ACTION_CALL))
    }

    @Test
    fun `groups fold and the search finds blocks in folded ones`() {
        val h = harness()
        h.newRule()
        EventPaletteFolds.toggle("Player")
        h.frame()
        assertTrue(h.hasText("▸ Player"))
        assertTrue(h.paletteNodes().none { it.layoutKey == EVENT_ACTION_GIVE })
        h.type(EventsFields.SEARCH, "giv")
        assertEquals(listOf(EVENT_ACTION_GIVE), h.paletteNodes().map { it.layoutKey })
        EventPaletteFolds.openAll()
    }

    @Test
    fun `values start with what the trigger sets and follow the lists and inputs`() {
        fun groups(
            trigger: String?,
            text: String = "",
            vararg actions: EventAction,
        ) = EventBlocksModel.valueGroups(true, trigger, text, listOf("item", "Bad name"), EventBlocksModel.toBlocks(actions.toList()))

        fun tags(group: ValueGroup) = group.items.map { it.tag }
        val death = groups("player_death").first()
        assertEquals("Trigger", death.title)
        assertEquals(listOf("{player}", "{event.killer}", "{event.cause}"), tags(death))
        assertTrue("{player}" !in tags(groups(EVENT_TRIGGER_VARIABLE_CHANGE, "coins").first()))
        assertTrue("{player}" in tags(groups(EVENT_TRIGGER_VARIABLE_CHANGE, "player.coins").first()))
        val lists = groups("player_join", actions = arrayOf(everyAction[8], everyAction[11])).associateBy { it.title }
        assertTrue("{count(winners)}" in tags(lists.getValue("Lists")))
        assertTrue("{loop.item}" in lists.getValue("Values").tail.map { it.tag })
        val own = groups(null).first()
        assertEquals("Inputs" to listOf("{input.item}"), own.title to tags(own))
        assertEquals(listOf("Values"), EventBlocksModel.valueGroups(false, "player_join", "", emptyList(), emptyList()).map { it.title })
    }

    @Test
    fun `number boxes take values, which are saved as values`() {
        val h = harness()
        h.newRule()
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_WAIT, seconds = 60)))
        h.frame()
        val wait =
            h.state.blocks.roots
                .single()
        h.state.blocks.insertValue(wait, 0, ValueItem("Online", "{online}"))
        assertEquals("{online}", wait.seconds)
        assertEquals(
            "{online}",
            h.state.blocks
                .toActions()!!
                .single()
                .secondsValue,
        )
        assertEquals("This box takes a plain number", EventBlocksModel.valueRefusal(wait, 0, extras = false))
    }

    // ---- Limits ----

    @Test
    fun `the server's limits decide how many blocks and tests fit`() {
        val h = harness(limits = EventLimits(blocks = 2, tests = 1))
        h.newRule()
        h.state.blocks.load(List(2) { EventAction(EVENT_ACTION_STOP) })
        h.frame()
        assertTrue(h.hasText("2 blocks max"))
        h.state.blocks.paste()
        h.state.blocks.load(listOf(EventAction(EVENT_ACTION_UNTIL, condition = EventCondition(left = "1", right = "1"))))
        val until =
            h.state.blocks.roots
                .single()
        h.state.blocks.addTest(until, "and")
        assertEquals(1, until.conditions.size)
    }

    @Test
    fun `a rule of 256 blocks draws boxes only for what it shows`() {
        val h = harness(limits = EventLimits(blocks = 256))
        h.newRule()
        h.state.blocks.load(List(256) { EventAction(EVENT_ACTION_BROADCAST, "line $it") })
        h.frame()
        assertEquals(256, h.state.blocks.count)
        val area = h.state.blocks.canvasBounds
        val shown = h.fields().count { it.key.startsWith(EventsFields.BLOCK) && it.bounds.y >= area.y && it.bounds.bottom <= area.bottom }
        assertTrue(shown in 1..20, "$shown")
        // Nothing recomposes or relays out while nothing changes.
        assertFalse(h.host.frame(10_000_000_000))
    }

    // ---- My blocks ----

    @Test
    fun `the third tab lists own blocks, and a new one is made with inputs`() {
        val h = harness()
        h.state.switchTab(EventsTab.BLOCKS)
        h.frame()
        assertTrue(h.hasText("Reward"))
        assertTrue(h.hasText("Inputs: item, count"))
        h.click("New block")
        assertTrue(h.state.defining)
        assertTrue(h.hasText("Define"))
        assertFalse(h.hasButton("Test"))
        h.type(EventsFields.NAME, "reward")
        h.click("Add input")
        h.type(EventsFields.input(0), "who")
        h.click(h.palette(EVENT_ACTION_BROADCAST))
        h.type(
            h.state.blocks.fieldKey(
                h.state.blocks.roots
                    .single(),
                0,
            ),
            "hi {input.who}",
        )
        h.state.save()
        assertEquals("Another block of yours is already called \"reward\".", h.toasts.last().message)
        h.type(EventsFields.NAME, "Greet")
        h.state.save()
        val saved = h.blockSaves.single()
        assertEquals(EventBlockDef("", "Greet", listOf("who"), saved.actions), saved)
        h.answer("save_block")
        assertFalse(h.state.editing)
        assertEquals(EventsTab.BLOCKS, h.state.tab)
        assertEquals(ToastKind.SUCCESS, h.toasts.last().kind)
        assertEquals(1, h.blockRequests)
    }

    @Test
    fun `deleting a block asks first and says why it was refused`() {
        val h = harness()
        h.state.switchTab(EventsTab.BLOCKS)
        h.frame()
        h.click("Delete")
        assertEquals("Delete Reward?", h.confirms.single().title)
        assertEquals(listOf("reward"), h.blockDeletes)
        h.answer("delete_block", success = false, message = "\"Reward\" is still used by rule \"x\".")
        assertEquals("Couldn't delete", h.toasts.last().title)
    }

    @Test
    fun `a call block has a box for each input and says when its block is gone`() {
        val h = harness()
        h.newRule()
        h.state.blocks.load(emptyList())
        h.frame()
        h.type(EventsFields.SEARCH, "Reward")
        h.click(h.paletteNodes().first { it.layoutKey == "call:reward" })
        val call =
            h.state.blocks.roots
                .single()
        assertEquals("Reward", h.state.blocks.labelOf(call))
        h.type(h.state.blocks.fieldKey(call, 1), "3")
        assertEquals(
            mapOf("count" to "3"),
            h.state.blocks
                .toActions()!!
                .single()
                .inputs,
        )
        h.session.ownBlocks = EventBlocksView("blocks", loaded = true)
        h.frame()
        assertEquals("Deleted block", h.state.blocks.labelOf(call))
        assertTrue(h.hasText("remove it"))
        h.type(EventsFields.NAME, "x")
        h.state.save()
        assertTrue("missing" in h.toasts.last().message, h.toasts.last().message)
    }

    // ---- Test run ----

    private fun run(
        actions: List<EventAction>,
        trigger: EventTrigger = EventTrigger("player_join"),
        limits: EventLimits = EventLimits(),
        samples: EventTestSamples = EventTestSamples(),
    ) = EventTestRun(samples, "rule", "12:00", Random(1), limits, mapOf("reward" to reward), trigger).run(actions)

    private fun EventTestResult.texts() = lines.map { it.text }

    @Test
    fun `a call runs the block's own steps indented, with its inputs, and only the call is marked`() {
        val call = EventAction(EVENT_ACTION_CALL, block = "reward", inputs = mapOf("item" to "diamond", "count" to "{who.level}3"))
        val result = run(listOf(call, EventAction(EVENT_ACTION_CALL, block = "gone")))
        assertEquals(
            listOf("Do Reward (item: diamond, count: 03)", "Give Steve 3 × diamond", "Block 2: that block of yours no longer exists."),
            result.texts(),
        )
        assertEquals(1, result.lines[1].depth)
        assertEquals(mapOf(1 to 1, 2 to 1), result.counts)
    }

    @Test
    fun `lists start empty and loop items are restored`() {
        val result =
            run(
                listOf(
                    EventAction(EVENT_ACTION_BROADCAST, "{count(w)}"),
                    EventAction(EVENT_ACTION_LIST_ADD, "{player}", variable = "w"),
                    EventAction(EVENT_ACTION_LIST_ADD, "Alex", variable = "w"),
                    EventAction(
                        EVENT_ACTION_EACH_ITEM,
                        variable = "w",
                        body = listOf(EventAction(EVENT_ACTION_TELL, "{loop.index} {loop.item}", target = "{player}")),
                    ),
                    EventAction(EVENT_ACTION_LIST_REMOVE, variable = "w", amount = "5"),
                    EventAction(EVENT_ACTION_BROADCAST, "[{loop.item}] {all(w)}"),
                ),
            )
        assertTrue("Say to everyone: 0" in result.texts())
        assertTrue("Tell Steve: 2 Alex" in result.texts())
        assertTrue("Block 6: w has no item 5." in result.texts())
        assertEquals("Say to everyone: [] Steve, Alex", result.texts().last())
    }

    @Test
    fun `values in number boxes, read answers and player blocks are worked out`() {
        val result =
            run(
                listOf(
                    EventAction(EVENT_ACTION_READ, "data get {player}", variable = "n", pick = EVENT_PICK_NUMBER),
                    EventAction(EVENT_ACTION_WAIT, secondsValue = "{n}"),
                    EventAction(EVENT_ACTION_WAIT, secondsValue = "{player}"),
                    EventAction(EVENT_ACTION_EFFECT, "speed", target = "{player}", secondsValue = "{n * 2}", amount = "2"),
                    EventAction(EVENT_ACTION_TELEPORT, "Nobody", target = "{player}"),
                    EventAction(EVENT_ACTION_KICK, "bye", target = "@a"),
                ),
                samples = EventTestSamples(values = mapOf(EventTestSamples.READ_ANSWER to "Steve has 12.0f health")),
            )
        assertEquals(
            listOf(
                "Read /data get Steve. Set {n} to 12",
                "Wait 12s, skipped",
                "Block 3: \"Steve\" isn't a number.",
                "Give Steve speed level 2 for 24s",
                "Block 5: \"Nobody\" isn't x y z or an online player.",
                "Block 6: @a isn't online.",
            ),
            result.texts(),
        )
    }

    @Test
    fun `triggers fill their details, and calls and steps stop where the server stops them`() {
        fun say(text: String) = listOf(EventAction(EVENT_ACTION_BROADCAST, text))
        val command =
            run(
                say("{event.arg2}|{event.killer}"),
                EventTrigger(EVENT_TRIGGER_COMMAND, text = "x"),
                samples =
                    EventTestSamples(
                        values =
                            mapOf(
                                "event.args" to "a b",
                            ),
                    ),
            )
        assertEquals(listOf("Say to everyone: b|"), command.texts())
        val web = run(say("{web.name} {player}."), EventTrigger(EVENT_TRIGGER_WEB_REQUEST, text = "v"))
        assertEquals(listOf("Say to everyone: Alex ."), web.texts())

        val forever = EventBlockDef("f", "F", actions = listOf(EventAction(EVENT_ACTION_CALL, block = "f")))
        val deep =
            EventTestRun(EventTestSamples(), "r", "12:00", Random(1), EventLimits(), mapOf("f" to forever))
                .run(forever.actions)
        assertEquals("\"F\" block 1: blocks call each other more than 16 deep.", deep.texts().last())
        val capped =
            run(
                listOf(EventAction(EVENT_ACTION_REPEAT, times = 50, body = say("x"))),
                limits = EventLimits(steps = 10, repeat = 20),
            )
        assertEquals("Repeat 20 times", capped.texts().first())
        assertEquals("Stopped after 10 blocks: check the repeat blocks.", capped.texts().last())
        assertNotNull(
            run(listOf(EventAction(EVENT_ACTION_EACH_PLAYER, body = listOf(EventAction(EVENT_ACTION_SET, "1", variable = "player.a"))))),
        )
    }

    @Test
    fun `the test view offers the trigger's samples`() {
        val h = harness()
        h.edit(
            eventRule("r", trigger = EventTrigger("player_death"), actions = listOf(EventAction(EVENT_ACTION_BROADCAST, "{event.killer}"))),
        )
        h.click("Test")
        h.type(EventsFields.testExtra(0), "Herobrine")
        assertTrue(h.hasText("Say to everyone: Herobrine"))
    }

    @Test
    fun `history counts merged runs and summaries name the newer kinds`() {
        val h = harness()
        h.history(listOf(eventRun("r").copy(count = 4)))
        assertTrue(h.hasText("×4"))
        assertEquals(
            "give {player} bread, Reward",
            EventsModel.actionsSummary(
                listOf(give("bread", "1"), EventAction(EVENT_ACTION_CALL, block = "reward")),
                mapOf("reward" to "Reward"),
            ),
        )
        for (trigger in triggers) assertTrue(EventsModel.triggerSummary(trigger) != trigger.kind, trigger.kind)
    }
}
