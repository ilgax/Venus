package dev.ilgax.venus.client.ui.render.font

import dev.ilgax.venus.client.ui.core.UiRuntime
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads typefaces on demand into `config/venus/fonts`. Nothing is fetched until a
 * face is picked, only from its pinned release URL, and a file is kept only when its SHA-256
 * matches, so a cached font is always the exact file Venus was built against.
 */
internal object FontDownloads {
    sealed interface State {
        data object Missing : State

        data class Downloading(
            val progress: Float,
        ) : State

        data object Ready : State

        data class Failed(
            val reason: String,
        ) : State
    }

    private val LOGGER = LoggerFactory.getLogger("venus")
    private val states = ConcurrentHashMap<FontFile, State>()
    private val client by lazy {
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build()
    }

    fun file(face: FontFile): Path =
        UiRuntime
            .gameDirectory()
            .resolve("config")
            .resolve("venus")
            .resolve("fonts")
            .resolve(face.fileName)

    /** Whether [face] can be drawn now; checked once per face, then tracked as downloads run. */
    fun state(face: FontFile): State {
        if (!face.downloadable) return State.Ready
        return states.computeIfAbsent(face) { if (Files.isRegularFile(file(it))) State.Ready else State.Missing }
    }

    /** Starts downloading [face] unless it's already here or on its way; [done] runs when it's ready. */
    fun download(
        face: FontFile,
        done: () -> Unit = {},
    ) {
        if (!face.downloadable) return
        val current = state(face)
        if (current == State.Ready || current is State.Downloading) return
        states[face] = State.Downloading(0f)
        Thread({ fetch(face, done) }, "Venus font download").apply { isDaemon = true }.start()
    }

    private fun fetch(
        face: FontFile,
        done: () -> Unit,
    ) {
        val target = file(face)
        val partial = target.resolveSibling(target.fileName.toString() + ".part")
        runCatching {
            Files.createDirectories(target.parent)
            val request =
                HttpRequest
                    .newBuilder(URI(face.url))
                    .timeout(Duration.ofMinutes(2))
                    .GET()
                    .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            check(response.statusCode() == 200) { "the server answered ${response.statusCode()}" }
            val length = response.headers().firstValueAsLong("Content-Length").orElse(-1L)
            val digest = MessageDigest.getInstance("SHA-256")
            response.body().use { input ->
                Files.newOutputStream(partial).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        total += read
                        if (length > 0) states[face] = State.Downloading((total.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(hash == face.sha256) { "the file didn't match its checksum" }
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onSuccess {
            states[face] = State.Ready
            done()
        }.onFailure { error ->
            runCatching { Files.deleteIfExists(partial) }
            LOGGER.warn("Venus could not download the {} font", face.label, error)
            states[face] = State.Failed(error.message ?: error.javaClass.simpleName)
        }
    }

    /** Test hook: forget what was checked or downloaded. */
    internal fun resetForTest() = states.clear()
}
