package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendEventsHandler
import io.papermc.paper.advancement.AdvancementDisplay
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerAdvancementDoneEvent

/** Tells the events engine what happened in the game, after every other plugin had its say. */
class PaperEventListener(
    private val events: BackendEventsHandler,
) : Listener {
    /** Also gets player deaths, as [PlayerDeathEvent] is a kind of [EntityDeathEvent]. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onDeath(event: EntityDeathEvent) {
        val entity = event.entity
        // Breaking an armor stand is not killing something.
        if (entity is ArmorStand) return
        // The one behind the damage, so whoever shot a projectile.
        val killer = event.damageSource.causingEntity
        if (event is PlayerDeathEvent) {
            val cause = event.deathMessage()?.let(::plain).orEmpty()
            events.onPlayerDeath(event.entity.name, killer?.let(::nameOf), cause)
        }
        if (killer is Player && killer.uniqueId != entity.uniqueId) events.onPlayerKill(killer.name, nameOf(entity))
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        val block = event.block
        events.onBlockBreak(
            event.player.name,
            block.world.worldId(),
            shortId(block.type.key.toString()),
            block.x,
            block.y,
            block.z,
        )
    }

    /** A door or bed comes as one event with both halves, so it counts once. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlace(event: BlockPlaceEvent) {
        if (!event.canBuild()) return
        val block = event.blockPlaced
        events.onBlockPlace(
            event.player.name,
            block.world.worldId(),
            shortId(block.type.key.toString()),
            block.x,
            block.y,
            block.z,
        )
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onAdvancement(event: PlayerAdvancementDoneEvent) {
        val display: AdvancementDisplay = event.advancement.display ?: return
        events.onAdvancement(
            event.player.name,
            event.advancement.key.toString(),
            plain(display.title()),
        )
    }

    private fun nameOf(entity: Entity): String = if (entity is Player) entity.name else shortId(entity.type.key.toString())

    private fun plain(component: net.kyori.adventure.text.Component): String = PlainTextComponentSerializer.plainText().serialize(component)
}
