package dev.ilgax.venus.auth

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

object AuthorizedKeys {
    private lateinit var keysFile: File
    private val keys = ConcurrentHashMap<String, String>()

    data class Entry(
        val publicKeyBase64: String,
        val comment: String,
        val fingerprint: String,
    )

    fun init(dataFolder: File) {
        val keysDir = File(dataFolder, "keys")
        keysDir.mkdirs()
        keysFile = File(keysDir, "authorized_keys.txt")
        if (!keysFile.exists()) keysFile.createNewFile()
        loadFromDisk()
    }

    @Synchronized
    private fun loadFromDisk() {
        keys.clear()
        keysFile.readLines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val parts = trimmed.split(Regex("\\s+"), limit = 2)
            keys.putIfAbsent(parts[0], parts.getOrElse(1) { "" })
        }
    }

    fun isAuthorized(publicKeyBase64: String): Boolean = keys.containsKey(publicKeyBase64.trim())

    @Synchronized
    fun authorize(
        publicKeyBase64: String,
        comment: String,
    ) {
        val normalized = publicKeyBase64.trim()
        if (keys.containsKey(normalized)) return
        commit(keys.toMutableMap().apply { this[normalized] = comment })
    }

    @Synchronized
    fun tryAuthorize(
        publicKeyBase64: String,
        comment: String,
        maxUsers: Int,
    ): Boolean {
        val normalized = publicKeyBase64.trim()
        if (keys.containsKey(normalized)) return true
        if (keys.size >= maxUsers) return false
        commit(keys.toMutableMap().apply { this[normalized] = comment })
        return true
    }

    @Synchronized
    fun removeEntryByFingerprint(fingerprint: String): Entry? {
        val removed = list().firstOrNull { it.fingerprint == fingerprint } ?: return null
        commit(keys.toMutableMap().apply { remove(removed.publicKeyBase64) })
        return removed
    }

    fun list(): List<Entry> = keys.entries.map { (base64, comment) -> Entry(base64, comment, computeFingerprint(base64)) }

    fun count(): Int = keys.size

    private fun computeFingerprint(publicKeyBase64: String): String =
        try {
            Handshake.fingerprint(Handshake.decodePublicKey(publicKeyBase64))
        } catch (_: Exception) {
            "(invalid key)"
        }

    private fun commit(updated: Map<String, String>) {
        rewriteFile(updated)
        keys.clear()
        keys.putAll(updated)
    }

    private fun rewriteFile(updated: Map<String, String>) {
        val content =
            updated.entries.joinToString("\n") { (base64, comment) ->
                if (comment.isEmpty()) base64 else "$base64 $comment"
            }
        val tmp = keysFile.toPath().resolveSibling("authorized_keys.txt.tmp")
        Files.write(tmp, content.toByteArray())
        Files.move(tmp, keysFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
