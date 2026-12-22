package dev.ilgax.venus.backend

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors

/** Posts a webhook body; [done] gets null on success, or what went wrong. It may run on another thread. */
fun interface EventWebhookSender {
    fun send(
        url: String,
        body: String,
        done: (String?) -> Unit,
    )
}

/** Sends webhooks with the JDK client on a background thread, so a slow endpoint never holds up the server. */
class HttpEventWebhookSender : EventWebhookSender {
    private val client: HttpClient by lazy {
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .executor(
                Executors.newSingleThreadExecutor { runnable ->
                    Thread(runnable, "Venus webhooks").apply { isDaemon = true }
                },
            ).build()
    }

    override fun send(
        url: String,
        body: String,
        done: (String?) -> Unit,
    ) {
        val request =
            HttpRequest
                .newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("User-Agent", "Venus")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        client
            .sendAsync(request, HttpResponse.BodyHandlers.discarding())
            .whenComplete { response, error ->
                done(
                    when {
                        error != null -> "couldn't reach it (${error.cause?.message ?: error.message ?: error.javaClass.simpleName})"
                        response.statusCode() !in 200..299 -> "answered HTTP ${response.statusCode()}"
                        else -> null
                    },
                )
            }
    }
}
