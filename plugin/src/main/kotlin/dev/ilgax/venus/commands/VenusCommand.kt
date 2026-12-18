package dev.ilgax.venus.commands

import dev.ilgax.venus.VenusPlugin
import dev.ilgax.venus.backend.BackendApprovalService
import dev.ilgax.venus.backend.BackendFilesHandler
import dev.ilgax.venus.config.VenusConfig
import io.papermc.paper.command.brigadier.BasicCommand
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender

class VenusCommand(
    private val plugin: VenusPlugin,
    private val approvals: BackendApprovalService,
    private val files: BackendFilesHandler,
    /** This server's key fingerprint, which players compare against the Venus trust screen. */
    private val serverKeyFingerprint: () -> String = { "unknown" },
) : BasicCommand {
    override fun execute(
        stack: CommandSourceStack,
        args: Array<String>,
    ) {
        val sender = stack.sender

        if (args.isEmpty()) {
            sender.sendMessage("Usage: venus allow | venus deny | venus reload | venus list | venus revoke <fingerprint> | venus key")
            return
        }

        when (args[0].lowercase()) {
            "allow" -> if (requireConsole(sender)) sender.sendMessage(approvals.allowNextPending().message)

            "deny" -> if (requireConsole(sender)) sender.sendMessage(approvals.denyNextPending().message)

            "reload" -> {
                if (sender !is ConsoleCommandSender && !sender.hasPermission("venus.reload")) {
                    sender.sendMessage("You don't have permission to use this command.")
                    return
                }
                VenusConfig.load(plugin)
                files.reload()
                sender.sendMessage("Venus config reloaded.")
                plugin.logger.info("Venus config reloaded by ${sender.name}.")
            }

            "list" -> if (requireConsole(sender)) approvals.listAuthorized().forEach { sender.sendMessage(it) }

            "revoke" -> {
                if (!requireConsole(sender)) return
                if (args.size < 2) {
                    sender.sendMessage("Usage: venus revoke <fingerprint>")
                    return
                }
                sender.sendMessage(approvals.revoke(args[1], sender.name).message)
            }

            "key" -> {
                // The public key's fingerprint is no secret: anyone may read it to check a trust screen.
                sender.sendMessage("Venus server key: ${serverKeyFingerprint()}")
                sender.sendMessage("Players see this on the Venus trust screen the first time they connect.")
            }

            else -> {
                sender.sendMessage("Unknown subcommand. Use allow, deny, reload, list, revoke, or key.")
            }
        }
    }

    private fun requireConsole(sender: CommandSender): Boolean {
        if (sender is ConsoleCommandSender) return true
        sender.sendMessage("This command can only be run from the console.")
        return false
    }
}
