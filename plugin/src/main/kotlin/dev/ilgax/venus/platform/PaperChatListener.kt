package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendChatHandler
import dev.ilgax.venus.protocol.CHAT_KIND_DEATH
import dev.ilgax.venus.protocol.CHAT_KIND_JOIN
import dev.ilgax.venus.protocol.CHAT_KIND_LEAVE
import dev.ilgax.venus.protocol.CHAT_KIND_SAY
import io.papermc.paper.event.player.AsyncChatEvent
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.server.BroadcastMessageEvent
import org.bukkit.event.server.ServerCommandEvent

/**
 * Tells the Chat tab what was said, after every other plugin had its say, so cancelled and muted messages are
 * left out. Private messages aren't chat events. Vanilla /say and /me have no event of their own, so they are
 * taken from the command events.
 */
class PaperChatListener(
    private val chat: BackendChatHandler,
    private val online: () -> Collection<Player> = { Bukkit.getOnlinePlayers() },
) : Listener {
    /** Runs on a chat thread. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onChat(event: AsyncChatEvent) {
        chat.onChat(event.player.name, event.player.uniqueId, plain(event.message()))
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        event.joinMessage()?.let { about(CHAT_KIND_JOIN, event.player, it) }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        event.quitMessage()?.let { about(CHAT_KIND_LEAVE, event.player, it) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onDeath(event: PlayerDeathEvent) {
        event.deathMessage()?.let { about(CHAT_KIND_DEATH, event.player, it) }
    }

    /** Broadcasts by plugins and Venus's rules. Ones only some players get, such as to admins, are left out. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBroadcast(event: BroadcastMessageEvent) {
        if (!event.recipients.containsAll(online())) return
        chat.record(CHAT_KIND_SAY, "", null, plain(event.message()))
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerCommand(event: PlayerCommandPreprocessEvent) {
        said(event.player, event.message.removePrefix("/"))
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onServerCommand(event: ServerCommandEvent) {
        said(event.sender, event.command.removePrefix("/"))
    }

    private fun said(
        sender: CommandSender,
        command: String,
    ) {
        val name = command.substringBefore(' ').lowercase().removePrefix("minecraft:")
        val text = command.substringAfter(' ', "").trim()
        if (name !in SAY_COMMANDS || text.isEmpty()) return
        // The event comes before the server checks whether the sender may run it.
        if (!sender.hasPermission("minecraft.command.$name")) return
        val player = sender as? Player
        val who = player?.name ?: "Server"
        val line = if (name == "me") "* $who $text" else "[$who] $text"
        chat.record(CHAT_KIND_SAY, who, player?.uniqueId, line)
    }

    private fun about(
        kind: String,
        player: Player,
        message: Component,
    ) = chat.record(kind, player.name, player.uniqueId, plain(message))

    private fun plain(component: Component): String = PlainTextComponentSerializer.plainText().serialize(component)

    private companion object {
        val SAY_COMMANDS = setOf("say", "me")
    }
}
