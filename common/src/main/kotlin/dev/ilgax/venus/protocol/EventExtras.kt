package dev.ilgax.venus.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * What servers with VenusProtocol.EVENT_EXTRAS add to the Events page: their limits, areas, more triggers
 * and blocks, and blocks of one's own.
 */

/** How big rules may get on a server. The defaults are what a server allows unless its config says otherwise. */
@Serializable
data class EventLimits(
    /** Blocks in one rule or own block. */
    val blocks: Int = 128,
    /** How deep if and loop blocks may nest. */
    val depth: Int = 8,
    /** Tests in one condition. */
    val tests: Int = 6,
    /** Turns of a repeat or repeat-until. */
    val repeat: Int = 1_000,
    /** Steps one run may take. */
    val steps: Int = 10_000,
    /** Rules on the server. */
    val rules: Int = 128,
) {
    /** These limits kept between 1 and [HARD]. */
    fun coerced(): EventLimits =
        EventLimits(
            blocks.coerceIn(1, HARD.blocks),
            depth.coerceIn(1, HARD.depth),
            tests.coerceIn(1, HARD.tests),
            repeat.coerceIn(1, HARD.repeat),
            steps.coerceIn(1, HARD.steps),
            rules.coerceIn(1, HARD.rules),
        )

    companion object {
        /** What servers that send no limits allow. */
        val LEGACY =
            EventLimits(
                MAX_EVENT_BLOCKS,
                MAX_EVENT_DEPTH,
                MAX_EVENT_CONDITIONS,
                MAX_EVENT_REPEAT,
                MAX_EVENT_RUN_STEPS,
                MAX_EVENT_RULES,
            )

        /** The most a config can raise them to. */
        val HARD = EventLimits(256, 10, 8, 10_000, 100_000, 256)
    }
}

/** A box of blocks in one world; the two corners are inclusive and may come in any order. */
@Serializable
data class EventArea(
    val world: String,
    val x1: Int,
    val y1: Int,
    val z1: Int,
    val x2: Int,
    val y2: Int,
    val z2: Int,
)

/** A block of one's own: [actions] that rules run with a call block, reading its [inputs] as {input.name}. */
@Serializable
data class EventBlockDef(
    /** Empty in a save asks the server to create the block. */
    val id: String,
    val name: String,
    val inputs: List<String> = emptyList(),
    val actions: List<EventAction> = emptyList(),
)

@Serializable
data class EventBlocksGetPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int = 0,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(offset >= 0) { "offset must be non-negative" }
    }
}

/** One page of the server's own blocks. */
@Serializable
data class EventBlocksPacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val offset: Int,
    val total: Int,
    val blocks: List<EventBlockDef>,
    @SerialName("next_offset") val nextOffset: Int? = null,
    /** Blocks that can't run, by id, with why. */
    val problems: Map<String, String> = emptyMap(),
)

/** Creates (empty id) or replaces a block; answered with an [EventResultPacket] whose rule_id is the block's id. */
@Serializable
data class EventBlockSavePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    val block: EventBlockDef,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
    }
}

@Serializable
data class EventBlockDeletePacket(
    val type: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("block_id") val blockId: String,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= MAX_REQUEST_ID_LENGTH) { "request_id is invalid" }
        require(blockId.length <= MAX_EVENT_RULE_ID_LENGTH) { "block_id is too long" }
    }
}

const val EVENT_TRIGGER_PLAYER_DEATH = "player_death"
const val EVENT_TRIGGER_PLAYER_KILL = "player_kill"
const val EVENT_TRIGGER_BLOCK_BREAK = "block_break"
const val EVENT_TRIGGER_BLOCK_PLACE = "block_place"
const val EVENT_TRIGGER_AREA_ENTER = "area_enter"
const val EVENT_TRIGGER_ADVANCEMENT = "advancement"
const val EVENT_TRIGGER_COMMAND = "command"
const val EVENT_TRIGGER_VARIABLE_CHANGE = "variable_change"
const val EVENT_TRIGGER_WEB_REQUEST = "web_request"

val EVENT_EXTRA_TRIGGER_KINDS: List<String> =
    listOf(
        EVENT_TRIGGER_PLAYER_DEATH,
        EVENT_TRIGGER_PLAYER_KILL,
        EVENT_TRIGGER_BLOCK_BREAK,
        EVENT_TRIGGER_BLOCK_PLACE,
        EVENT_TRIGGER_AREA_ENTER,
        EVENT_TRIGGER_ADVANCEMENT,
        EVENT_TRIGGER_COMMAND,
        EVENT_TRIGGER_VARIABLE_CHANGE,
        EVENT_TRIGGER_WEB_REQUEST,
    )

/** Runs one of the server's own blocks ([EventAction.block]). */
const val EVENT_ACTION_CALL = "call"

/** Runs [EventAction.text] as a console command and puts what it answers into [EventAction.variable]. */
const val EVENT_ACTION_READ = "read"
const val EVENT_ACTION_LIST_ADD = "list_add"
const val EVENT_ACTION_LIST_REMOVE = "list_remove"
const val EVENT_ACTION_LIST_CLEAR = "list_clear"

/** Runs [EventAction.body] for every item of the list [EventAction.variable], setting {loop.item} and {loop.index}. */
const val EVENT_ACTION_EACH_ITEM = "each_item"
const val EVENT_ACTION_GIVE = "give"
const val EVENT_ACTION_TELEPORT = "teleport"
const val EVENT_ACTION_TITLE = "title"
const val EVENT_ACTION_SOUND = "sound"
const val EVENT_ACTION_EFFECT = "effect"
const val EVENT_ACTION_KICK = "kick"

val EVENT_EXTRA_ACTION_KINDS: List<String> =
    listOf(
        EVENT_ACTION_CALL,
        EVENT_ACTION_READ,
        EVENT_ACTION_LIST_ADD,
        EVENT_ACTION_LIST_REMOVE,
        EVENT_ACTION_LIST_CLEAR,
        EVENT_ACTION_EACH_ITEM,
        EVENT_ACTION_GIVE,
        EVENT_ACTION_TELEPORT,
        EVENT_ACTION_TITLE,
        EVENT_ACTION_SOUND,
        EVENT_ACTION_EFFECT,
        EVENT_ACTION_KICK,
    )

/** Holds when the list named on the right has the value on the left, ignoring case. */
const val EVENT_CONDITION_IN_LIST = "in_list"

/** Read blocks keep every line of the answer, joined by spaces. */
const val EVENT_PICK_ALL = "all"

/** Read blocks keep the first number of the answer. */
const val EVENT_PICK_NUMBER = "number"
val EVENT_PICKS: List<String> = listOf(EVENT_PICK_ALL, EVENT_PICK_NUMBER)

/** The most a rule or own block takes as UTF-8 JSON, so that it fits in a packet. */
const val MAX_EVENT_RULE_BYTES: Int = 12_000
const val MAX_EVENT_BLOCK_DEFS: Int = 64
const val MAX_EVENT_BLOCK_INPUTS: Int = 4
const val MAX_EVENT_GIVE_COUNT: Int = 6_400
const val MAX_EVENT_EFFECT_LEVEL: Int = 256
const val MAX_EVENT_EFFECT_SECONDS: Int = 1_000_000

/** Own blocks calling each other stop this deep. */
const val MAX_EVENT_CALL_DEPTH: Int = 16
