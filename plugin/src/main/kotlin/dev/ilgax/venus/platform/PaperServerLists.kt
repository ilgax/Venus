package dev.ilgax.venus.platform

import com.destroystokyo.paper.profile.PlayerProfile
import dev.ilgax.venus.backend.BackendActionOutcome
import dev.ilgax.venus.backend.BackendServerLists
import dev.ilgax.venus.protocol.LIST_BANS
import dev.ilgax.venus.protocol.LIST_IP_BANS
import dev.ilgax.venus.protocol.LIST_OPERATORS
import dev.ilgax.venus.protocol.LIST_WHITELIST
import dev.ilgax.venus.protocol.ServerListEntry
import io.papermc.paper.ban.BanListType
import net.kyori.adventure.text.Component
import net.minecraft.server.players.NameAndId
import org.bukkit.BanEntry
import org.bukkit.OfflinePlayer
import org.bukkit.ban.IpBanList
import org.bukkit.ban.ProfileBanList
import org.bukkit.craftbukkit.CraftServer
import org.bukkit.plugin.java.JavaPlugin
import java.net.InetAddress
import java.util.Date
import java.util.UUID

internal class PaperServerLists(
    private val plugin: JavaPlugin,
    private val remember: (UUID, String) -> Unit = { _, _ -> },
) : BackendServerLists {
    override fun entries(list: String): List<ServerListEntry>? =
        when (list) {
            LIST_WHITELIST -> plugin.server.whitelistedPlayers.map { it.entry() }
            LIST_OPERATORS ->
                plugin.server.operators.map {
                    it.entry().let { entry ->
                        entry.copy(level = opLevel(it.uniqueId, entry.name))
                    }
                }
            LIST_BANS -> {
                val bans: ProfileBanList = plugin.server.getBanList(BanListType.PROFILE)
                bans.getEntries<BanEntry<PlayerProfile>>().mapNotNull { ban ->
                    val profile = ban.banTarget
                    val id = profile.id ?: return@mapNotNull null
                    val name = profile.name?.takeIf { it.isNotBlank() } ?: id.toString()
                    remember(id, name)
                    ban.listed(id.toString(), name)
                }
            }
            LIST_IP_BANS -> {
                val bans: IpBanList = plugin.server.getBanList(BanListType.IP)
                // The stored text, so an entry is never looked up as a host name.
                @Suppress("DEPRECATION")
                bans.getEntries<BanEntry<InetAddress>>().map { it.listed("", it.target) }
            }
            else -> null
        }

    private fun OfflinePlayer.entry(): ServerListEntry {
        val known = name
        if (known != null) remember(uniqueId, known)
        return ServerListEntry(uuid = uniqueId.toString(), name = known ?: uniqueId.toString())
    }

    private fun BanEntry<*>.listed(
        uuid: String,
        name: String,
    ) = ServerListEntry(
        uuid = uuid,
        name = name,
        reason = reason,
        source = source,
        created = created.time,
        expires = expiration?.time,
    )

    /** Bukkit only knows whether someone is an operator, so the level comes from the server underneath. */
    private fun opLevel(
        uuid: UUID,
        name: String,
    ): Int? =
        (plugin.server as? CraftServer)
            ?.handle
            ?.ops
            ?.get(NameAndId(uuid, name))
            ?.permissions()
            ?.level()
            ?.id()

    override fun defaultOpLevel(): Int? =
        (plugin.server as? CraftServer)
            ?.server
            ?.operatorUserPermissions()
            ?.level()
            ?.id()

    override fun whitelistOn(): Boolean = plugin.server.hasWhitelist()

    override fun setWhitelistOn(enabled: Boolean): BackendActionOutcome {
        // The vanilla command, which also kicks unlisted players where the server enforces the list.
        val command = if (enabled) "minecraft:whitelist on" else "minecraft:whitelist off"
        if (plugin.server.hasWhitelist() != enabled && !plugin.server.dispatchCommand(plugin.server.consoleSender, command)) {
            return BackendActionOutcome(false, "The server refused that.")
        }
        return BackendActionOutcome(true, if (enabled) "Whitelist turned on." else "Whitelist turned off.")
    }

    override fun addressOf(viewer: UUID): String? =
        plugin.server
            .getPlayer(viewer)
            ?.address
            ?.address
            ?.hostAddress

    override fun banIp(
        ip: String,
        reason: String,
        expiresAt: Long?,
    ): BackendActionOutcome {
        val bans: IpBanList = plugin.server.getBanList(BanListType.IP)
        // [ip] is a checked IPv4 literal, so no name is looked up.
        bans.addBan(InetAddress.getByName(ip), reason, expiresAt?.let { Date(it) }, "Venus")
        plugin.server.onlinePlayers
            .filter { it.address?.address?.hostAddress == ip }
            .forEach { it.kick(Component.text(reason)) }
        return BackendActionOutcome(true, "$ip banned.")
    }

    override fun pardonIp(ip: String): BackendActionOutcome {
        val bans: IpBanList = plugin.server.getBanList(BanListType.IP)
        @Suppress("DEPRECATION")
        bans.pardon(ip)
        return BackendActionOutcome(true, "$ip unbanned.")
    }
}
