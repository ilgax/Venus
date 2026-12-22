package dev.ilgax.venus.backend

import dev.ilgax.venus.protocol.EventBlockDef
import dev.ilgax.venus.protocol.EventLimits
import dev.ilgax.venus.protocol.EventRunPacket

/** A for-each-player in progress; [previous] is what {player} was before it. */
internal class EachLoop(
    val names: List<String>,
    val previous: String,
) {
    var index = 0
}

/** A for-each-item in progress over a snapshot of the list; [previousItem] and [previousIndex] come back after it. */
internal class ItemLoop(
    val items: List<String>,
    val previousItem: String?,
    val previousIndex: String?,
) {
    var index = 0
}

/** Where a run is in one program: the rule's own, or that of an own block it called. */
internal class EventFrame(
    val program: EventProgram,
    /** What {input.name} reads in this frame. */
    val inputs: Map<String, String> = emptyMap(),
    /** The own block's name, or null for the rule itself. */
    val name: String? = null,
) {
    /** The next op of [program] to run. */
    var pc = 0

    /** Turns left for each repeat, and turns taken for each repeat-until, by the index of its loop op. */
    val counters = IntArray(program.ops.size)

    /** Where each running for-each-player is, by the index of its start op. */
    val players = mutableMapOf<Int, EachLoop>()

    /** Where each running for-each-item is, by the index of its start op. */
    val items = mutableMapOf<Int, ItemLoop>()
}

/** One firing of a rule. Its fields change under the engine's lock. */
internal class EventRun(
    val ruleId: String,
    val ruleName: String,
    /** The rule and the player it runs for; no two runs share one at a time. */
    val key: String,
    val at: Long,
    val reason: String,
    root: EventFrame,
    val placeholders: MutableMap<String, String>,
    /** The own blocks as they were when the run started. */
    val blocks: Map<String, EventBlockDef>,
    val limits: EventLimits,
    /** Whether the trigger fires often, so successful runs share a history entry. */
    val frequent: Boolean,
    /** How many variable change rules in a row led to this run. */
    val chain: Int,
) {
    val frames = ArrayDeque<EventFrame>().apply { add(root) }

    /** The compiled programs of the own blocks called so far, by id. */
    val programs = mutableMapOf<String, EventProgram>()

    /** The block running now (or last), as the editor counts them, for the history. */
    var current = 0
    var currentTotal = root.program.blocks
    var currentBlock: String? = null

    /** Ops run so far, to stop runaway loops; and blocks done (an if or a loop counts once), for the summary. */
    var executed = 0
    var done = 0

    /** How many successful runs this one's history entry stands for. */
    var count = 1

    /** For-each-player blocks already noted for skipping players. */
    val cappedLoops = mutableSetOf<String>()

    /** What a profile or backup step is waiting for, e.g. "Backing up". */
    var waitingOn: String? = null
    var link: String? = null

    /** The Minekt script a script step started, so the history can show its log. */
    var script: String? = null

    /** Minekt's job number for that script run, which tags its log lines. */
    var scriptJob: Int? = null
    var task: BackendTask? = null
    var waitingSeconds = 0

    /** The thread taking this run through its blocks right now, or null between those turns. */
    var executingOn: Thread? = null

    /** Whether the run waits for something that takes a while; a read only takes a tick, so it doesn't count. */
    val waiting: Boolean get() = waitingSeconds > 0 || (waitingOn != null && waitingOn != READING)
    var pendingWebhooks = 0
    var finished = false
    var stopped: String? = null

    private val failures = mutableListOf<String>()
    private var moreFailures = 0

    val succeeded: Boolean get() = finished && pendingWebhooks == 0 && stopped == null && failures.isEmpty()

    fun fail(message: String) {
        if (failures.size < MAX_KEPT_FAILURES) failures += message else moreFailures++
    }

    fun toPacket(): EventRunPacket {
        val complete = finished && pendingWebhooks == 0
        val where = "(block $current of $currentTotal${currentBlock?.let { " in \"$it\"" }.orEmpty()})"
        val extra = failures.size - 1 + moreFailures
        val message =
            when {
                stopped != null -> stopped!!
                !finished && waitingSeconds > 0 -> "Waiting ${BackendEventsHandler.formatSeconds(waitingSeconds)} $where"
                !finished && waitingOn != null -> "$waitingOn $where"
                !finished -> "Running block $current of $currentTotal"
                failures.isNotEmpty() -> failures.first() + if (extra > 0) " (and $extra more)" else ""
                !complete -> "Sending webhook..."
                else -> if (done == 1) "Done" else "Done, $done blocks run"
            }
        val success =
            when {
                stopped != null -> false
                !complete -> null
                else -> failures.isEmpty()
            }
        return EventRunPacket(
            ruleId,
            ruleName,
            at,
            reason.take(MAX_REASON_TEXT),
            success,
            message.take(MAX_RUN_MESSAGE),
            link,
            script,
            count = count,
        )
    }

    companion object {
        /** What [waitingOn] says during a read step. */
        const val READING = "Reading"

        private const val MAX_REASON_TEXT = 100
        private const val MAX_RUN_MESSAGE = 200
        private const val MAX_KEPT_FAILURES = 20
    }
}
