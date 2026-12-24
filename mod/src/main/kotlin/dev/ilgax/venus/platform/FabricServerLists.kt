package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendActionOutcome
import dev.ilgax.venus.backend.BackendServerLists
import dev.ilgax.venus.protocol.LIST_BANS
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.ServerListEntry
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.players.IpBanListEntry
import net.minecraft.server.players.NameAndId
import java.io.IOException
import java.util.Date
import java.util.UUID

internal class FabricServerLists(
    private val serverProvider: () -> MinecraftServer?,
    private val remember: (NameAndId) -> Unit = {},
) : BackendServerLists {
    override fun entries(list: String): List<ServerListEntry>? {
        val players = serverProvider()?.playerList ?: return null
        return when (list) {
            LIST_WHITELIST -> players.whiteList.entries.mapNotNull { it.user?.entry() }
            LIST_OPERATORS ->
                players.ops.entries.mapNotNull { op ->
                    op.user?.entry()?.copy(level = op.permissions().level().id())
                }
            LIST_BANS ->
                players.bans.entries.mapNotNull { ban ->
                    ban.user?.entry()?.copy(
                        reason = ban.reason,
                        source = ban.source,
                        created = ban.created?.time,
                        expires = ban.expires?.time,
                    )
                }
            LIST_IP_BANS ->
                players.ipBans.entries.mapNotNull { ban ->
                    ban.user?.let { ip ->
                        ServerListEntry(
                            uuid = "",
                            name = ip,
                            reason = ban.reason,
                            source = ban.source,
                            created = ban.created?.time,
                            expires = ban.expires?.time,
                        )
                    }
                }
            else -> null
        }
    }

    private fun NameAndId.entry(): ServerListEntry {
        remember(this)
        return ServerListEntry(uuid = id().toString(), name = name())
    }

    override fun whitelistOn(): Boolean = serverProvider()?.isUsingWhitelist == true

    override fun setWhitelistOn(enabled: Boolean): BackendActionOutcome {
        val server = serverProvider() ?: return BackendActionOutcome(false, "Server unavailable.")
        server.setUsingWhitelist(enabled)
        if (enabled) server.kickUnlistedPlayers()
        return BackendActionOutcome(true, if (enabled) "Whitelist turned on." else "Whitelist turned off.")
    }

    override fun defaultOpLevel(): Int =
        // Venus makes operators at this level (see FabricBackendPlayers).
        net.minecraft.server.permissions.LevelBasedPermissionSet.ADMIN
            .level()
            .id()

    override fun addressOf(viewer: UUID): String? = serverProvider()?.playerList?.getPlayer(viewer)?.ipAddress

    override fun banIp(
        ip: String,
        reason: String,
        expiresAt: Long?,
    ): BackendActionOutcome {
        val players = serverProvider()?.playerList ?: return BackendActionOutcome(false, "Server unavailable.")
        players.ipBans.add(IpBanListEntry(ip, Date(), "Venus", expiresAt?.let { Date(it) }, reason))
        if (!save(players.ipBans)) return BackendActionOutcome(false, "Failed to save IP ban list.")
        players.getPlayersWithAddress(ip).toList().forEach { it.connection.disconnect(Component.literal(reason)) }
        return BackendActionOutcome(true, "$ip banned.")
    }

    override fun pardonIp(ip: String): BackendActionOutcome {
        val players = serverProvider()?.playerList ?: return BackendActionOutcome(false, "Server unavailable.")
        players.ipBans.remove(ip)
        if (!save(players.ipBans)) return BackendActionOutcome(false, "Failed to save IP ban list.")
        return BackendActionOutcome(true, "$ip unbanned.")
    }

    private fun save(list: net.minecraft.server.players.IpBanList): Boolean =
        try {
            list.save()
            true
        } catch (_: IOException) {
            false
        }
}
