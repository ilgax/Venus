package dev.ilgax.venus.backend

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

internal val silentLogger =
    object : BackendLogger {
        override fun info(message: String) = Unit

        override fun warning(message: String) = Unit

        override fun warning(
            message: String,
            error: Throwable,
        ) = Unit
    }

internal fun Path.put(
    path: String,
    content: String,
) {
    val target = resolve(path)
    target.parent.createDirectories()
    target.writeText(content)
}

internal fun writeZip(
    zip: Path,
    files: Map<String, String>,
) {
    zip.parent.createDirectories()
    ZipOutputStream(Files.newOutputStream(zip)).use { out ->
        files.forEach { (name, content) ->
            out.putNextEntry(ZipEntry(name))
            out.write(content.toByteArray())
            out.closeEntry()
        }
    }
}

/** Every file under this folder with its content, but for the restore's own files. */
internal fun Path.snapshot(): Map<String, String> =
    Files.walk(this).use { paths ->
        paths
            .filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
            .toList()
            .associate { relativize(it).joinToString("/") to it.readText() }
            .filterKeys { !it.startsWith(".venus-restore/") && !it.endsWith("restore.json") && !it.endsWith("restore.lock") }
    }

internal fun copyTree(
    from: Path,
    to: Path,
) {
    Files.walk(from).use { paths ->
        paths.forEach { path ->
            val target = to.resolve(from.relativize(path))
            if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                target.createDirectories()
            } else {
                Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
            }
        }
    }
}
