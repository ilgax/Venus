package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.EventCommand
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin

private const val PREFIX = "venus"

/** What to do to make the registered event commands match the wanted ones. */
internal data class EventCommandPlan(
    val remove: Set<String>,
    val add: List<EventCommand>,
)

/** Plans the change from the [registered] names to [wanted], leaving names [taken] by other commands alone. */
internal fun planEventCommands(
    registered: Set<String>,
    wanted: List<EventCommand>,
    taken: (String) -> Boolean,
): EventCommandPlan =
    EventCommandPlan(
        remove = registered - wanted.map { it.name }.toSet(),
        add = wanted.filter { it.name !in registered && !taken(it.name) },
    )

/**
 * The commands event rules listen for, put in the server's command map, which keeps them over a datapack
 * reload. [run] gets the name, the player ("" for the console) and what was typed after it.
 */
internal class PaperEventCommands(
    private val plugin: JavaPlugin,
    private val run: (String, String, String) -> Unit,
) {
    private val registered = mutableMapOf<String, VenusEventCommand>()

    private inner class VenusEventCommand(
        name: String,
        var opsOnly: Boolean,
    ) : Command(name) {
        override fun testPermissionSilent(target: CommandSender): Boolean = !opsOnly || target.isOp

        override fun execute(
            sender: CommandSender,
            commandLabel: String,
            args: Array<String>,
        ): Boolean {
            // A mob running it through /execute is neither a player nor the console.
            if (sender is Entity && sender !is Player) return true
            if (testPermissionSilent(sender)) run(name, (sender as? Player)?.name.orEmpty(), args.joinToString(" "))
            return true
        }
    }

    /** Whether a command called [name] exists that isn't ours, as a name, an alias or behind a namespace. */
    fun taken(name: String): Boolean =
        plugin.server.commandMap.knownCommands.entries.any { (key, command) ->
            key.substringAfter(':').equals(name, ignoreCase = true) && command !is PaperEventCommands.VenusEventCommand
        }

    fun set(commands: List<EventCommand>) {
        val map = plugin.server.commandMap
        val plan = planEventCommands(registered.keys, commands, ::taken)
        var changed = false
        plan.remove.forEach { name ->
            val command = registered.remove(name) ?: return@forEach
            listOf(name, "$PREFIX:$name").forEach { key ->
                if (map.knownCommands[key] === command) map.knownCommands.remove(key)
            }
            changed = true
        }
        commands.forEach { wanted ->
            val command = registered[wanted.name] ?: return@forEach
            if (command.opsOnly != wanted.opsOnly) {
                command.opsOnly = wanted.opsOnly
                changed = true
            }
        }
        plan.add.forEach { wanted ->
            val command = VenusEventCommand(wanted.name, wanted.opsOnly)
            map.register(PREFIX, command)
            registered[wanted.name] = command
            changed = true
        }
        if (changed) plugin.server.onlinePlayers.forEach { it.updateCommands() }
    }
}
