package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendEventsHandler
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.minecraft.advancements.AdvancementHolder
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import java.util.UUID

/**
 * Tells the events engine what happened in the game. Block placing, block breaking and advancements come from
 * mixins, which also load where no backend runs (the client's own server); nothing happens until [register] is called.
 */
object FabricEventHooks {
    @Volatile
    private var events: BackendEventsHandler? = null

    /** The death messages taken just before dying, as the combat tracker forgets them during the death. */
    private val deathMessages = mutableMapOf<UUID, String>()

    fun register(handler: BackendEventsHandler) {
        events = handler
        ServerLivingEntityEvents.ALLOW_DEATH.register { entity, _, _ ->
            if (entity is ServerPlayer) deathMessages[entity.uuid] = entity.combatTracker.deathMessage.string
            true
        }
        ServerLivingEntityEvents.AFTER_DEATH.register(::onDeath)
    }

    /** [player] has broken what was [block]; refused breaks never get here. */
    @JvmStatic
    fun onBlockBroken(
        player: ServerPlayer,
        level: ServerLevel,
        pos: BlockPos,
        block: Block,
    ) {
        events?.onBlockBreak(player.name.string, level.worldId(), blockId(block), pos.x, pos.y, pos.z)
    }

    /** A block was placed; dispensers and the like have no player and don't count. */
    @JvmStatic
    fun onBlockPlaced(
        player: Player?,
        level: Level,
        pos: BlockPos,
        block: Block,
    ) {
        if (player !is ServerPlayer || level !is ServerLevel) return
        events?.onBlockPlace(player.name.string, level.worldId(), blockId(block), pos.x, pos.y, pos.z)
    }

    /** [player] has just completed [advancement]. Those without a display, such as recipes, are left out. */
    @JvmStatic
    fun onAdvancement(
        player: ServerPlayer,
        advancement: AdvancementHolder,
    ) {
        val display = advancement.value().display().orElse(null) ?: return
        events?.onAdvancement(player.name.string, advancement.id().toString(), display.title().string)
    }

    private fun onDeath(
        entity: LivingEntity,
        source: DamageSource,
    ) {
        val handler = events ?: return
        // The one behind the damage, so whoever shot a projectile.
        val killer = source.entity
        if (entity is ServerPlayer) {
            val cause = deathMessages.remove(entity.uuid) ?: source.getLocalizedDeathMessage(entity).string
            handler.onPlayerDeath(entity.name.string, killer?.let(::nameOf), cause)
        }
        if (killer is ServerPlayer && killer !== entity) handler.onPlayerKill(killer.name.string, nameOf(entity))
    }

    /** A player's name, or the entity's type id. */
    private fun nameOf(entity: Entity): String =
        if (entity is ServerPlayer) entity.name.string else shortId(EntityType.getKey(entity.type).toString())

    private fun blockId(block: Block): String = shortId(BuiltInRegistries.BLOCK.getKey(block).toString())
}
