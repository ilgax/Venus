package dev.ilgax.venus.backend

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Told of an accepted request; returns false when no rule listens to [hook]. Called on a server thread of its own. */
internal fun interface EventWebListener {
    fun request(
        hook: String,
        body: String,
        fields: Map<String, String>,
    ): Boolean
}

/**
 * The small HTTP server behind web request triggers: `POST /hook/<name>` with the configured token. The
 * token is never logged and never reaches a tag.
 */
internal class EventWebServer(
    private val logger: BackendLogger,
    private val listener: EventWebListener,
    /** How long one request may hold a thread. */
    private val timeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
    private val nanos: () -> Long = System::nanoTime,
) {
    private var config = BackendEventWebConfig()

    /** Stops the running server; null when none runs. */
    private var stopper: (() -> Unit)? = null

    @Volatile
    var listening: Boolean = false
        private set

    private var windowStart = 0L
    private var windowCount = 0

    /** Starts, stops or restarts the server when [wanted] differs from what was last applied. */
    @Synchronized
    fun update(wanted: BackendEventWebConfig) {
        if (wanted == config) return
        stop()
        config = wanted
        if (wanted.port == 0) return
        if (wanted.token.length < MIN_TOKEN_LENGTH) {
            logger.warning("Venus events.web is off: the token needs at least $MIN_TOKEN_LENGTH characters.")
            return
        }
        start(wanted)
    }

    @Synchronized
    fun stop() {
        listening = false
        stopper?.invoke()
        stopper = null
        config = BackendEventWebConfig()
    }

    private fun start(wanted: BackendEventWebConfig) {
        try {
            val server = HttpServer.create(InetSocketAddress(wanted.address, wanted.port), 0)
            val watchdog: ScheduledExecutorService =
                ScheduledThreadPoolExecutor(1, daemons("Venus web watchdog")).apply { removeOnCancelPolicy = true }
            val workers =
                ThreadPoolExecutor(
                    THREADS,
                    THREADS,
                    0,
                    TimeUnit.SECONDS,
                    ArrayBlockingQueue(QUEUE),
                    daemons("Venus web"),
                )
            server.executor = limited(workers, watchdog)
            server.createContext("/") { exchange -> handle(exchange, wanted.token) }
            server.start()
            listening = true
            stopper = {
                server.stop(0)
                workers.shutdownNow()
                watchdog.shutdownNow()
            }
            logger.info("Venus events.web listens on ${wanted.address}:${wanted.port}")
        } catch (e: Exception) {
            logger.warning("Venus events.web could not listen on ${wanted.address}:${wanted.port}: ${e.message}")
        } catch (e: LinkageError) {
            logger.warning("Venus events.web needs the jdk.httpserver module, which this Java doesn't have.")
        }
    }

    private fun daemons(name: String) = ThreadFactory { Thread(it, name).apply { isDaemon = true } }

    /**
     * Runs each request on [workers] and interrupts one that takes too long. The interrupt closes its
     * connection, so a client that sends slowly or not at all can't keep a thread.
     */
    private fun limited(
        workers: Executor,
        watchdog: ScheduledExecutorService,
    ) = Executor { task ->
        workers.execute {
            val thread = Thread.currentThread()
            val guard = Any()
            var done = false
            val alarm =
                watchdog.schedule({ synchronized(guard) { if (!done) thread.interrupt() } }, timeoutMillis, TimeUnit.MILLISECONDS)
            try {
                task.run()
            } finally {
                synchronized(guard) { done = true }
                alarm.cancel(false)
                Thread.interrupted()
            }
        }
    }

    private fun handle(
        exchange: HttpExchange,
        token: String,
    ) {
        try {
            val status = respond(exchange, token)
            exchange.sendResponseHeaders(status, -1)
        } catch (e: Exception) {
            // The request itself is left out: its address may carry the token.
            logger.warning("Venus events.web could not answer a request: ${e.javaClass.simpleName}")
        } finally {
            exchange.close()
        }
    }

    @Synchronized
    private fun allow(): Boolean {
        val now = nanos()
        if (windowCount == 0 || now - windowStart >= TimeUnit.SECONDS.toNanos(1)) {
            windowStart = now
            windowCount = 0
        }
        return ++windowCount <= REQUESTS_PER_SECOND
    }

    private fun respond(
        exchange: HttpExchange,
        token: String,
    ): Int {
        if (!allow()) return TOO_MANY
        val query = form(exchange.requestURI.rawQuery.orEmpty())
        val headers = exchange.requestHeaders
        val given =
            headers
                .getFirst("Authorization")
                ?.takeIf { it.startsWith(BEARER, ignoreCase = true) }
                ?.substring(BEARER.length)
                ?.trim()
                ?: headers.getFirst("X-Venus-Token")
                ?: query["token"]
        if (given == null || !same(given, token)) return UNAUTHORIZED
        if (exchange.requestMethod != "POST") return BAD_METHOD
        val path = exchange.requestURI.path
        val hook = path.removePrefix(HOOK_PATH)
        if (!path.startsWith(HOOK_PATH) || hook.isEmpty()) return NOT_FOUND
        val bytes = exchange.requestBody.readNBytes(MAX_BODY + 1)
        if (bytes.size > MAX_BODY) return TOO_LARGE
        val body = bytes.toString(Charsets.UTF_8).replace(token, HIDDEN)
        val type = headers.getFirst("Content-Type").orEmpty().lowercase()
        val sent =
            when {
                // Looked at first: many tools send JSON labelled as a form.
                body.trimStart().startsWith("{") -> scalars(body)
                "application/x-www-form-urlencoded" in type -> form(body)
                else -> emptyMap()
            }
        val fields = LinkedHashMap<String, String>()
        (query + sent).forEach { (name, value) ->
            if (name != "token" && fields.size < MAX_FIELDS) {
                fields[fieldName(name)] = value.replace(token, HIDDEN).take(MAX_VALUE)
            }
        }
        return if (listener.request(hook, body.take(MAX_VALUE), fields)) ACCEPTED else NOT_FOUND
    }

    private fun same(
        given: String,
        token: String,
    ): Boolean {
        val digest = { text: String -> MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)) }
        return MessageDigest.isEqual(digest(given), digest(token))
    }

    private fun form(encoded: String): Map<String, String> =
        encoded
            .split('&')
            .filter { it.isNotEmpty() }
            .mapNotNull { pair ->
                runCatching {
                    URLDecoder.decode(pair.substringBefore('='), Charsets.UTF_8) to
                        URLDecoder.decode(pair.substringAfter('=', ""), Charsets.UTF_8)
                }.getOrNull()
            }.toMap()

    /** The top-level texts, numbers and booleans of a JSON object. */
    private fun scalars(body: String): Map<String, String> {
        val parsed = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyMap()
        return parsed.entries
            .mapNotNull { (name, value) ->
                (value as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { name to it.content }
            }.toMap()
    }

    private fun fieldName(name: String): String = name.lowercase().replace(NOT_IN_NAMES, "_")

    companion object {
        const val MIN_TOKEN_LENGTH = 16
        private const val REQUEST_TIMEOUT_MILLIS = 10_000L
        private const val THREADS = 2
        private const val QUEUE = 32
        private const val REQUESTS_PER_SECOND = 20
        private const val MAX_BODY = 8 * 1024
        private const val MAX_VALUE = 1_000
        private const val MAX_FIELDS = 32
        private const val ACCEPTED = 202
        private const val UNAUTHORIZED = 401
        private const val NOT_FOUND = 404
        private const val BAD_METHOD = 405
        private const val TOO_LARGE = 413
        private const val TOO_MANY = 429
        private const val HOOK_PATH = "/hook/"
        private const val BEARER = "Bearer "
        private const val HIDDEN = "***"
        private val NOT_IN_NAMES = Regex("[^a-z0-9_]")
    }
}
