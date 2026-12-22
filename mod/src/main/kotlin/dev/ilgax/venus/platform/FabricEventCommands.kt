package dev.ilgax.venus.platform

import com.mojang.brigadier.Command
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import dev.ilgax.venus.backend.EventCommand
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands

private const val ARGUMENTS = "args"

/**
 * The commands event rules listen for. A command stays in the dispatcher once registered; a name that is no
 * longer wanted can't be seen or run because its requirement fails. /reload builds a new dispatcher, which
 * [register] fills again. [run] gets the name, the player ("" for the console) and what was typed after it.
 */
internal class FabricEventCommands(
    private val isOperator: (CommandSourceStack) -> Boolean,
    private val run: (String, String, String) -> Unit,
) {
    /** By name, whether only operators may use it. */
    @Volatile
    private var wanted: Map<String, Boolean> = emptyMap()

    /** Marks a node in the dispatcher as one of ours. */
    private inner class Handler(
        private val name: String,
        private val hasArguments: Boolean,
    ) : Command<CommandSourceStack> {
        override fun run(context: CommandContext<CommandSourceStack>): Int {
            val source = context.source
            val args = if (hasArguments) StringArgumentType.getString(context, ARGUMENTS) else ""
            run(
                name,
                source.player
                    ?.name
                    ?.string
                    .orEmpty(),
                args,
            )
            return Command.SINGLE_SUCCESS
        }
    }

    /** Whether [name] is used by a command in [dispatcher] that isn't ours, namespaced forms included. */
    fun taken(
        dispatcher: CommandDispatcher<CommandSourceStack>,
        name: String,
    ): Boolean =
        dispatcher.root.children.any {
            it.name.substringAfter(':').equals(name, ignoreCase = true) && it.command !is FabricEventCommands.Handler
        }

    /** Makes [commands] the ones that work. Returns whether anything changed, so players need the new tree. */
    fun set(
        dispatcher: CommandDispatcher<CommandSourceStack>?,
        commands: List<EventCommand>,
    ): Boolean {
        val next = commands.associate { it.name to it.opsOnly }
        val changed = next != wanted
        wanted = next
        dispatcher?.let(::register)
        return changed
    }

    /** Adds the wanted commands [dispatcher] doesn't have yet, leaving other commands alone. */
    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        wanted.keys.forEach { name ->
            if (dispatcher.root.getChild(name) != null || taken(dispatcher, name)) return@forEach
            dispatcher.register(
                Commands
                    .literal(name)
                    .requires { allows(name, it) }
                    .executes(Handler(name, hasArguments = false))
                    .then(
                        Commands
                            .argument(ARGUMENTS, StringArgumentType.greedyString())
                            .executes(Handler(name, hasArguments = true)),
                    ),
            )
        }
    }

    private fun allows(
        name: String,
        source: CommandSourceStack,
    ): Boolean {
        val opsOnly = wanted[name] ?: return false
        // Something that isn't a player, such as a mob running it through /execute, is neither.
        if (source.entity != null && source.player == null) return false
        return !opsOnly || source.entity == null || isOperator(source)
    }
}
