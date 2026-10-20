package dev.ilgax.venus.backend

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** JSON requests and capped downloads for Modrinth and Hangar, with errors worded for the panel. */
internal class AddonHttp(
    private val service: String,
    private val userAgent: String,
    private val error: (String) -> AddonSourceException,
    private val client: HttpClient =
        HttpClient
            .newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build(),
) {
    fun get(url: String): String = send(request(url).GET().build()) ?: throw error("$service doesn't have that project or version.")

    /** Like [get], but null when the thing asked for doesn't exist. */
    fun getOrNull(url: String): String? = send(request(url).GET().build())

    fun post(
        url: String,
        body: String,
    ): String =
        send(
            request(url)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
        ) ?: throw error("$service doesn't have that project or version.")

    /** Downloads [url], failing when it is bigger than [maxBytes]. */
    fun download(
        url: String,
        maxBytes: Long,
    ): ByteArray {
        val request = request(url).timeout(Duration.ofSeconds(120)).GET().build()
        val response =
            try {
                client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            } catch (e: java.io.IOException) {
                throw error("Could not reach $service: ${e.message ?: e.javaClass.simpleName}")
            }
        response.body().use { input ->
            if (response.statusCode() != 200) throw error("$service download failed (HTTP ${response.statusCode()}).")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (output.size() > maxBytes) {
                    throw error("The file is bigger than Venus allows (${maxBytes / (1024 * 1024)} MB).")
                }
            }
            return output.toByteArray()
        }
    }

    private fun request(url: String): HttpRequest.Builder =
        HttpRequest
            .newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")

    /** The body, or null for a 404. */
    private fun send(request: HttpRequest): String? {
        val response =
            try {
                client.send(request, HttpResponse.BodyHandlers.ofString())
            } catch (e: java.io.IOException) {
                throw error("Could not reach $service: ${e.message ?: e.javaClass.simpleName}")
            }
        return when (response.statusCode()) {
            200 -> response.body()
            404 -> null
            429 -> throw error("$service is rate limiting this server; try again in a minute.")
            else -> throw error("$service answered HTTP ${response.statusCode()}.")
        }
    }
}
