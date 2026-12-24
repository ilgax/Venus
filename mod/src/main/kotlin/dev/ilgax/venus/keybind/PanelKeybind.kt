package dev.ilgax.venus.keybind

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.channel.ChannelClient
import dev.ilgax.venus.client.ui.ModularVenusScreen
import dev.ilgax.venus.client.ui.editor.UiEditorScreen
import dev.ilgax.venus.client.ui.module.AccessServices
import dev.ilgax.venus.client.ui.module.ActivityServices
import dev.ilgax.venus.client.ui.module.AddonServices
import dev.ilgax.venus.client.ui.module.BackupServices
import dev.ilgax.venus.client.ui.module.ChatServices
import dev.ilgax.venus.client.ui.module.ConfigFileServices
import dev.ilgax.venus.client.ui.module.EventServices
import dev.ilgax.venus.client.ui.module.FileToolServices
import dev.ilgax.venus.client.ui.module.ProfilerServices
import dev.ilgax.venus.client.ui.module.ServerListServices
import dev.ilgax.venus.client.ui.module.ServerLogServices
import dev.ilgax.venus.client.ui.module.ServerSettingsServices
import dev.ilgax.venus.client.ui.module.UiScreenServices
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.PanelPlaces
import dev.ilgax.venus.client.ui.profile.UiProfileController
import dev.ilgax.venus.gui.AuthToasts
import dev.ilgax.venus.state.AlertState
import dev.ilgax.venus.state.SessionState
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.input.KeyEvent
import net.minecraft.resources.Identifier

object PanelKeybind {
    private val category =
        KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("venus", "venus"),
        )

    private val keybind =
        KeyMapping(
            "key.venus.panel",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_F6,
            category,
        )

    fun register(
        channelClient: ChannelClient,
        profiles: UiProfileController,
        places: PanelPlaces,
    ) {
        KeyMappingHelper.registerKeyMapping(keybind)

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            while (keybind.consumeClick()) {
                val safeMode =
                    InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) ||
                        InputConstants.isKeyDown(InputConstants.KEY_RSHIFT)
                toggle(client, channelClient, profiles, places, safeMode)
            }
        }
    }

    /** The key that opens the panel, as the player has it bound. */
    fun keyName(): String = keybind.translatedKeyMessage.string

    fun matches(
        keyEvent: KeyEvent,
        textInputFocused: Boolean = false,
    ): Boolean {
        if (textInputFocused) {
            return keyEvent.key() == InputConstants.KEY_F6 && keyEvent.modifiers() == 0
        }
        return keyEvent.modifiers() == 0 && keybind.matches(keyEvent)
    }

    fun matchesRecovery(keyEvent: KeyEvent): Boolean = keyEvent.modifiers() and InputConstants.MOD_SHIFT != 0 && keybind.matches(keyEvent)

    private fun toggle(
        client: Minecraft,
        channelClient: ChannelClient,
        profiles: UiProfileController,
        places: PanelPlaces,
        safeMode: Boolean,
    ) {
        val services = services(client, channelClient, profiles, places)
        if (safeMode) {
            AuthToasts.dismiss()
            client.gui.setScreen(ModularVenusScreen(services, FactoryUiProfile.profile, safeMode = true))
        } else if (client.gui.screen() is ModularVenusScreen || client.gui.screen() is UiEditorScreen) {
            client.gui.setScreen(null)
        } else {
            val profile = profiles.resolve(SessionState.serverAddress)
            AuthToasts.dismiss()
            val screen = ModularVenusScreen(services, profile)
            client.gui.setScreen(screen)
            AlertState.takePending()?.let(screen::showAlert)
        }
    }

    private fun services(
        client: Minecraft,
        channelClient: ChannelClient,
        profiles: UiProfileController,
        places: PanelPlaces,
    ): UiScreenServices {
        lateinit var services: UiScreenServices
        services =
            UiScreenServices(
                sendConsoleCommand = channelClient::sendConsoleCommand,
                requestCompletions = channelClient::requestCompletions,
                subscribeLogs = channelClient::sendLogSubscribe,
                requestPlayerList = channelClient::sendPlayerListGet,
                requestPlayerDetail = channelClient::sendPlayerDetailGet,
                sendPlayerAction = { uuid, action, value ->
                    when (value) {
                        is Boolean -> channelClient.sendPlayerAction(uuid, action, value)
                        is String -> channelClient.sendPlayerAction(uuid, action, value)
                        is kotlinx.serialization.json.JsonElement -> channelClient.sendPlayerAction(uuid, action, value)
                        else -> channelClient.sendPlayerAction(uuid, action, null)
                    }
                },
                sendPlayerAdd = { name, list, reason -> channelClient.sendPlayerAdd(name, list, reason) },
                serverLists =
                    ServerListServices(
                        request = channelClient::requestServerList,
                        setWhitelist = channelClient::setWhitelist,
                        ipBan = channelClient::sendIpBan,
                        add = channelClient::sendPlayerAdd,
                    ),
                subscribeStats = channelClient::sendStatSubscribe,
                requestFileRoots = channelClient::requestFileRoots,
                saveFileRoot = channelClient::saveFileRoot,
                requestFileList = channelClient::requestFileList,
                sendFileAction = channelClient::sendFileAction,
                uploadFile = { local, root, destination, overwrite ->
                    channelClient.uploadFile(local, root, destination, overwrite)
                },
                downloadFile = channelClient::downloadFile,
                openFileEditor = channelClient::openFileEditor,
                saveEditedFile = channelClient::saveEditedFile,
                cancelFileTransfer = channelClient.fileTransfers::cancel,
                fileTools =
                    FileToolServices(
                        start = channelClient.fileTools::start,
                        cancel = channelClient.fileTools::cancel,
                        search = channelClient.fileTools::search,
                    ),
                profiles = profiles,
                places = places,
                addons =
                    AddonServices(
                        requestInfo = channelClient::requestAddonInfo,
                        search = channelClient::searchAddons,
                        requestVersions = channelClient::requestAddonVersions,
                        requestInstalled = channelClient::requestInstalledAddons,
                        action = channelClient::sendAddonAction,
                    ),
                events =
                    EventServices(
                        requestRules = channelClient::requestEventRules,
                        requestHistory = channelClient::requestEventHistory,
                        save = channelClient::saveEventRule,
                        action = channelClient::sendEventRuleAction,
                        requestBlocks = channelClient::requestEventBlocks,
                        saveBlock = channelClient::saveEventBlock,
                        deleteBlock = channelClient::deleteEventBlock,
                    ),
                configFiles =
                    ConfigFileServices(
                        requestFiles = channelClient::requestConfigFiles,
                        read = channelClient::readConfig,
                        save = channelClient::saveConfig,
                    ),
                serverSettings =
                    ServerSettingsServices(
                        request = channelClient::requestServerSettings,
                        save = channelClient::saveServerSettings,
                    ),
                activity = ActivityServices(request = channelClient::requestActivity),
                access =
                    AccessServices(
                        request = channelClient::requestAccessRequests,
                        decide = channelClient::decideAccess,
                        requestKeys = channelClient::requestAccessKeys,
                        revoke = channelClient::revokeAccessKey,
                    ),
                requestStatHistory = channelClient::requestStatHistory,
                chat = ChatServices(subscribe = channelClient::subscribeChat, send = channelClient::sendChat),
                serverLogs =
                    ServerLogServices(
                        requestFiles = channelClient::requestLogFiles,
                        read = channelClient::readLog,
                        cancel = channelClient::cancelLogRead,
                    ),
                backups =
                    BackupServices(
                        requestStatus = channelClient::requestBackupStatus,
                        saveSettings = channelClient::saveBackupSettings,
                        action = channelClient::sendBackupAction,
                        restorePreview = channelClient::requestRestorePreview,
                    ),
                profiler =
                    ProfilerServices(
                        requestStatus = channelClient::requestProfilerStatus,
                        action = channelClient::sendProfilerAction,
                    ),
                alertThresholdChanged = channelClient::subscribeAlerts,
                openEditor = { profile ->
                    client.gui.setScreen(UiEditorScreen(services, profile, SessionState.serverAddress))
                },
            )
        return services
    }
}
