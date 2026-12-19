package dev.ilgax.venus.client.ui.render

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.PlayerFaceExtractor
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.world.entity.player.PlayerSkin
import net.minecraft.world.item.component.ResolvableProfile
import java.util.UUID

/**
 * Players' real faces. Someone on this server already has their skin loaded by the game; anyone else
 * is looked up in the background through Minecraft's own skin cache. Only accounts from Mojang (version 4
 * UUIDs) are looked up, since the ids a cracked server makes up have no skin.
 */
object SkinHeads {
    private val ids = HashMap<String, UUID?>()
    private val profiles = HashMap<UUID, ResolvableProfile>()

    /** Draws the face of [uuid] and returns true, or returns false while it loads or when there is no skin of their own. */
    fun draw(
        g: GuiGraphicsExtractor,
        uuid: String,
        x: Int,
        y: Int,
        size: Int,
    ): Boolean {
        val id = ids.getOrPut(uuid) { parse(uuid) } ?: return false
        val skin = skin(id)?.takeIf { it.body() != DefaultPlayerSkin.get(id).body() } ?: return false
        PlayerFaceExtractor.extractRenderState(g, skin, x, y, size)
        return true
    }

    private fun skin(id: UUID): PlayerSkin? {
        val minecraft = Minecraft.getInstance()
        minecraft.connection?.getPlayerInfo(id)?.let { return it.skin }
        if (!lookedUp(id)) return null
        val profile = profiles.getOrPut(id) { ResolvableProfile.createUnresolved(id) }
        val found = minecraft.playerSkinRenderCache().lookup(profile)
        if (!found.isDone || found.isCompletedExceptionally) return null
        return found.join().orElse(null)?.playerSkin()
    }

    /** [uuid] as an id, or null when it isn't one (an add-on's tile uses its project id). */
    internal fun parse(uuid: String): UUID? = runCatching { UUID.fromString(uuid) }.getOrNull()

    /** Whether Mojang can know [id]. */
    internal fun lookedUp(id: UUID): Boolean = id.version() == 4
}
