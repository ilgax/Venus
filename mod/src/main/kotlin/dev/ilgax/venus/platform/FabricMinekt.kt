package dev.ilgax.venus.platform

import dev.ilgax.venus.backend.BackendMinekt
import net.fabricmc.loader.api.FabricLoader
import java.util.concurrent.CompletableFuture
import java.util.function.BiFunction
import java.util.function.Supplier

/**
 * Minekt's scripts through its documented `minekt:host` object share (docs/server.md in Minekt): a map of
 * plain JDK values, so Venus needs none of Minekt's classes. Minekt puts a new map there for every server
 * run and removes it when the server stops, so it's looked up on each call rather than kept.
 */
@Suppress("UNCHECKED_CAST")
internal class FabricMinekt private constructor(
    private val host: Map<String, Any?>,
) : BackendMinekt {
    override fun scripts(): List<String> = (host["scripts"] as Supplier<List<String>>).get().toList()

    override fun run(
        name: String,
        args: List<String>,
        began: (String?) -> Unit,
        ended: (reason: String, error: String?) -> Unit,
        job: (Int) -> Unit,
    ) {
        val start = host["run"] as BiFunction<String, List<String>, CompletableFuture<Map<String, Any?>>>
        start.apply(name, args.toList()).whenComplete { result, failure ->
            if (failure != null || result == null) {
                began(failure?.message ?: "Minekt didn't say why")
                return@whenComplete
            }
            if (result["started"] != true) {
                began(result["error"] as? String ?: "Minekt didn't say why")
                return@whenComplete
            }
            (result["job"] as? Number)?.let { job(it.toInt()) }
            began(null)
            (result["ended"] as? CompletableFuture<Map<String, Any?>>)?.whenComplete { end, _ ->
                if (end != null) ended(end["reason"] as? String ?: "finished", end["error"] as? String)
            }
        }
    }

    override fun logTail(
        name: String,
        lines: Int,
    ): List<String> = (host["logTail"] as BiFunction<String, Int, List<String>>).apply(name, lines).toList()

    companion object {
        private const val KEY = "minekt:host"
        private const val VERSION = 1

        /** Minekt's host for the running server, or null without Minekt (or one too old to share it). */
        fun current(): FabricMinekt? {
            val host = FabricLoader.getInstance().objectShare.get(KEY) as? Map<String, Any?> ?: return null
            // Version 1's keys are frozen; a later version only adds keys, so anything from 1 up works.
            val version = host["version"] as? Int ?: return null
            if (version < VERSION) return null
            if (listOf("scripts", "run", "logTail").any { host[it] == null }) return null
            return FabricMinekt(host)
        }
    }
}
