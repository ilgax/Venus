package dev.ilgax.venus

import dev.ilgax.venus.auth.AuthorizedKeys
import dev.ilgax.venus.auth.Handshake
import dev.ilgax.venus.auth.KeyManager
import dev.ilgax.venus.backend.BackendIncomingChannel
import dev.ilgax.venus.backend.BackendRuntime
import dev.ilgax.venus.backend.ServerKeyNotice
import dev.ilgax.venus.channel.ChannelListener
import dev.ilgax.venus.commands.VenusCommand
import dev.ilgax.venus.config.VenusConfig
import dev.ilgax.venus.handlers.LogHandler
import dev.ilgax.venus.platform.PaperBackendPlatform
import dev.ilgax.venus.platform.PaperChatListener
import dev.ilgax.venus.platform.PaperEventListener
import dev.ilgax.venus.platform.toBackendPlayer
import dev.ilgax.venus.protocol.VenusChannels
import io.papermc.paper.event.player.AsyncChatEvent
import kotlinx.serialization.json.Json
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.DiscardedPayload
import net.minecraft.resources.Identifier
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.java.JavaPlugin

class VenusPlugin :
    JavaPlugin(),
    Listener {
    private val json = Json { ignoreUnknownKeys = true }
    private var runtime: BackendRuntime? = null
    private var logHandler: LogHandler? = null
    private var channelListener: ChannelListener? = null
    private var platform: PaperBackendPlatform? = null

    override fun onEnable() {
        VenusConfig.load(this)
        logger.info("Venus enabled")
        val keyManager = KeyManager(dataFolder)
        keyManager.loadOrGenerate()
        val keyFingerprint = Handshake.fingerprint(Handshake.decodePublicKey(keyManager.publicKeyBase64))
        logger.info(ServerKeyNotice.startupLine(keyFingerprint))
        AuthorizedKeys.init(dataFolder)

        val sendData = { player: Player, data: String -> sendPayloadToPlayer(player, VenusChannels.DATA, data) }
        val platform =
            PaperBackendPlatform(
                this,
                sendKeyPacket = { player, data -> sendPayloadToPlayer(player, VenusChannels.KEY, data) },
                sendAuthPacket = { player, data -> sendPayloadToPlayer(player, VenusChannels.AUTH, data) },
                sendReadyPacket = { player, data -> sendPayloadToPlayer(player, VenusChannels.READY, data) },
                sendErrorPacket = { player, data -> sendPayloadToPlayer(player, VenusChannels.ERROR, data) },
                sendDataPacket = sendData,
                sendTransferPacket = { player, data -> sendPayloadToPlayer(player, VenusChannels.TRANSFER, data) },
                selfFile = { file },
            )
        runtime = BackendRuntime.create(platform, json, keyManager)
        val rt = runtime!!
        logHandler = LogHandler(this, rt.logHandler)
        channelListener = ChannelListener(rt.channelHandler)
        logHandler!!.start()
        platform.onEventCommand = rt.events::onCommand
        this.platform = platform

        registerCommand("venus", VenusCommand(this, rt.approvals, rt.files) { keyFingerprint })
        server.pluginManager.registerEvents(this, this)
        server.pluginManager.registerEvents(PaperEventListener(rt.events), this)
        server.pluginManager.registerEvents(PaperChatListener(rt.chat), this)

        BackendIncomingChannel.entries.forEach { channel ->
            server.messenger.registerIncomingPluginChannel(this, channel.channel, channelListener!!)
        }
        // Tasks only start ticking once the server has finished starting.
        server.scheduler.runTask(
            this,
            Runnable {
                rt.events.start()
                rt.startStatHistory()
            },
        )
    }

    override fun onDisable() {
        logger.info("Venus disabled")
        logHandler?.stop()
        runtime?.shutdown()
        platform?.clearEventCommands()
        BackendIncomingChannel.entries.forEach { channel ->
            server.messenger.unregisterIncomingPluginChannel(this, channel.channel)
        }
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        runtime?.onPlayerJoin(event.player.toBackendPlayer())
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        runtime?.onPlayerQuit(event.player.toBackendPlayer())
    }

    /** Runs on a chat thread; the events engine moves the actions onto the server thread. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onChat(event: AsyncChatEvent) {
        runtime?.events?.onChat(event.player.name, PlainTextComponentSerializer.plainText().serialize(event.message()))
    }

    private fun sendPayloadToPlayer(
        player: Player,
        channel: String,
        data: String,
    ) {
        val id = channelId(channel)
        val packet = ClientboundCustomPayloadPacket(DiscardedPayload(id, data.toByteArray(Charsets.UTF_8)))
        (player as CraftPlayer).handle.connection.send(packet)
    }

    private fun channelId(channel: String): Identifier = Identifier.fromNamespaceAndPath("venus", channel.substringAfter(':'))
}
