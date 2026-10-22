package dev.ilgax.venus.backend

/** A file request that failed for a reason the client is told about; [code] is what the client sees. */
internal class FileFailure(
    val code: String,
    message: String,
) : RuntimeException(message)

internal fun fail(
    code: String,
    message: String,
): Nothing = throw FileFailure(code, message)

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
