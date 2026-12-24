package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendChatHandler
import dev.ilgax.venus.protocol.CHAT_KIND_DEATH
import dev.ilgax.venus.protocol.CHAT_KIND_JOIN
import dev.ilgax.venus.protocol.CHAT_KIND_LEAVE
import dev.ilgax.venus.protocol.CHAT_KIND_SAY
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.server.level.ServerPlayer

/**
 * Tells the Chat tab what was said, through Fabric's message events. Cancelled messages never reach these, and
 * private messages (/msg, /teammsg) go to single players, so they don't either.
 */
object FabricChatHooks {
    fun register(chat: BackendChatHandler) {
        ServerMessageEvents.CHAT_MESSAGE.register { message, sender, _ ->
            chat.onChat(sender.name.string, sender.uuid, message.decoratedContent().string)
        }
        // /say and /me.
        ServerMessageEvents.COMMAND_MESSAGE.register { message, source, params ->
            val player = source.player
            chat.record(
                CHAT_KIND_SAY,
                player?.name?.string ?: source.textName,
                player?.uuid,
                params.decorate(message.decoratedContent()).string,
            )
        }
        ServerMessageEvents.GAME_MESSAGE.register { server, message, overlay ->
            if (!overlay) onSystemMessage(chat, server.playerList.players, message)
        }
    }

    /** Joins, leaves and deaths are told apart by their translation key; advancements aren't chat. */
    internal fun onSystemMessage(
        chat: BackendChatHandler,
        online: List<ServerPlayer>,
        message: Component,
    ) {
        val translated = message.contents as? TranslatableContents
        val key = translated?.key.orEmpty()
        val kind =
            when {
                key.startsWith("multiplayer.player.joined") -> CHAT_KIND_JOIN
                key == "multiplayer.player.left" -> CHAT_KIND_LEAVE
                key.startsWith("death.") -> CHAT_KIND_DEATH
                key.startsWith("chat.type.advancement") -> return
                else -> CHAT_KIND_SAY
            }
        // The first argument of those is the player's name as shown, with any team prefix.
        val shown = if (kind == CHAT_KIND_SAY) null else (translated?.args?.firstOrNull() as? Component)?.string
        val player = shown?.let { name -> online.firstOrNull { it.displayName?.string == name } }
        chat.record(kind, player?.name?.string ?: shown.orEmpty(), player?.uuid, message.string)
    }
}
