package dev.ilgax.venus.state

import dev.ilgax.venus.protocol.AccessKeyEntry
import dev.ilgax.venus.protocol.AccessKeysPacket

/** The approved keys as the server last sent them; null until it has answered in this session. */
object AccessKeysState {
    @Volatile
    var keys: List<AccessKeyEntry>? = null
        private set

    /** How many keys the server has, also those a long list leaves out. */
    @Volatile
    var total: Int = 0
        private set

    fun update(packet: AccessKeysPacket) {
        total = packet.total
        keys = packet.keys
    }

    fun reset() {
        keys = null
        total = 0
    }
}
