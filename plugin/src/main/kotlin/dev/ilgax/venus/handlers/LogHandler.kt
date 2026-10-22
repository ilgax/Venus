package dev.ilgax.venus.handlers

import dev.ilgax.venus.backend.BackendLogHandler
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask

class LogHandler(
    private val plugin: JavaPlugin,
    internal val delegate: BackendLogHandler,
) {
    private var appender: VenusLogAppender? = null
    private var flushTask: BukkitTask? = null

    fun start() {
        val context = LogManager.getContext(false) as LoggerContext
        val rootLogger = context.configuration.rootLogger
        val newAppender =
            VenusLogAppender(APPENDER_NAME) { loggerName, message, thrown ->
                delegate.queueEvent(loggerName, message, thrown)
            }
        newAppender.start()
        rootLogger.addAppender(newAppender, Level.INFO, null)
        context.updateLoggers()
        appender = newAppender
        flushTask =
            plugin.server.scheduler.runTaskTimer(
                plugin,
                Runnable { delegate.flush() },
                BackendLogHandler.FLUSH_INTERVAL_TICKS,
                BackendLogHandler.FLUSH_INTERVAL_TICKS,
            )
    }

    fun stop() {
        flushTask?.cancel()
        flushTask = null
        val currentAppender = appender ?: return
        val context = LogManager.getContext(false) as LoggerContext
        context.configuration.rootLogger.removeAppender(currentAppender.name)
        context.updateLoggers()
        currentAppender.stop()
        appender = null
    }

    private class VenusLogAppender(
        name: String,
        private val onLine: (String, String, Throwable?) -> Unit,
    ) : AbstractAppender(name, null, null, true) {
        override fun append(event: LogEvent) {
            onLine(event.loggerName, event.message.formattedMessage, event.thrown)
        }
    }

    companion object {
        const val APPENDER_NAME = "VenusConsoleLogAppender"
    }
}
