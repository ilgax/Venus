package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.ADDON_SEARCH_PAGE_SIZE
import dev.ilgax.venus.protocol.AddonActionPacket
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonErrorPacket
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonInstalledGetPacket
import dev.ilgax.venus.protocol.AddonInstalledPacket
import dev.ilgax.venus.protocol.AddonProjectPacket
import dev.ilgax.venus.protocol.AddonSearchPacket
import dev.ilgax.venus.protocol.AddonSearchResultPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.protocol.AddonVersionsGetPacket
import dev.ilgax.venus.protocol.AddonVersionsPacket
import dev.ilgax.venus.protocol.MAX_ACTION_MESSAGE_LENGTH
import dev.ilgax.venus.protocol.MAX_ADDON_DESCRIPTION_LENGTH
import dev.ilgax.venus.protocol.MAX_ADDON_GALLERY_IMAGES
import dev.ilgax.venus.protocol.MAX_PACKET_SIZE
import dev.ilgax.venus.protocol.isModrinthImageUrl
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The Plugins / Mods page. Searches Modrinth for the server's loader and Minecraft version, and
 * installs, updates and removes jars in the plugins or mods folder. The server downloads from
 * Modrinth itself and checks each file's SHA-512 before writing it. Nothing is loaded live:
 * every change waits for a restart, and the page says so.
 *
 * All Modrinth and disk work runs on one background thread, so installs never race each other.
 */
class BackendAddonsHandler(
    private val platform: BackendPlatform,
    private val json: Json,
    private val sessionManager: SessionManager,
    private val api: ModrinthApi = HttpModrinthApi(USER_AGENT),
    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "venus-addons").apply { isDaemon = true }
        },
) {
    /** Changes made since the server started, by file name: installed, updated or removed. */
    private val pending = ConcurrentHashMap<String, String>()
    private val jarCache = ConcurrentHashMap<String, AddonJar>()

    /** What Modrinth said each jar is, by SHA-1; null when Modrinth doesn't know the file. */
    private val hashLookups = ConcurrentHashMap<String, Lookup>()
    private val projectTitles = ConcurrentHashMap<String, String>()
    private val projectIcons = ConcurrentHashMap<String, String>()

    @Volatile
    private var installedCache: InstalledList? = null

    fun handleInfo(
        player: BackendPlayer,
        data: String,
    ) {
        val packet = decode(AddonInfoGetPacket.serializer(), data, player) ?: return
        val env = environment()
        if (env == null) {
            sendError(player, packet.requestId, "This server can't manage plugins or mods.")
            return
        }
        send(
            player,
            AddonInfoPacket(
                type = "addon_info",
                requestId = packet.requestId,
                kind = env.kind.id,
                loaders = env.loaders,
                gameVersion = env.gameVersion,
                canInstall = platform.config.addons.install,
                pendingChanges = pending.size,
            ),
            AddonInfoPacket.serializer(),
        )
    }

    fun handleSearch(
        player: BackendPlayer,
        data: String,
    ) {
        val packet = decode(AddonSearchPacket.serializer(), data, player) ?: return
        runForRequest(player, packet.requestId) { env ->
            val facets = facets(env, packet.allVersions)
            val result = api.search(packet.query.trim(), facets, packet.sort, packet.offset, ADDON_SEARCH_PAGE_SIZE)
            val installed = installedProjectIds(env, refresh = false)
            val hits =
                result.hits.map { hit ->
                    AddonProjectPacket(
                        projectId = hit.projectId,
                        slug = hit.slug,
                        title = hit.title,
                        author = hit.author,
                        description = hit.description.take(MAX_ADDON_DESCRIPTION_LENGTH),
                        downloads = hit.downloads,
                        follows = hit.follows,
                        categories = shownCategories(env, hit.displayCategories.ifEmpty { hit.categories }),
                        installed = hit.projectId in installed,
                        iconUrl = hit.iconUrl?.takeIf(::isModrinthImageUrl),
                    )
                }
            val page =
                fit(hits) { slice ->
                    val next = packet.offset + slice.size
                    AddonSearchResultPacket(
                        type = "addon_search_result",
                        requestId = packet.requestId,
                        offset = packet.offset,
                        total = result.totalHits,
                        hits = slice,
                        nextOffset = next.takeIf { it < result.totalHits && slice.isNotEmpty() },
                    )
                }
            send(player, page, AddonSearchResultPacket.serializer())
        }
    }

    fun handleVersions(
        player: BackendPlayer,
        data: String,
    ) {
        val packet = decode(AddonVersionsGetPacket.serializer(), data, player) ?: return
        runForRequest(player, packet.requestId) { env ->
            val gameVersions = if (packet.allVersions) emptyList() else listOf(env.gameVersion)
            val versions =
                api
                    .projectVersions(packet.projectId, env.loaders, gameVersions)
                    .filter { it.primaryFile()?.filename?.endsWith(".jar") == true }
                    .take(MAX_VERSIONS)
                    .map { version ->
                        val file = version.primaryFile()!!
                        AddonVersionPacket(
                            id = version.id,
                            name = version.name.take(MAX_NAME),
                            number = version.versionNumber.take(MAX_NAME),
                            channel = version.versionType,
                            published = version.datePublished.take(10),
                            downloads = version.downloads,
                            fileName = file.filename.take(MAX_NAME * 2),
                            sizeBytes = file.size,
                            gameVersions = version.gameVersions.takeLast(MAX_GAME_VERSIONS),
                            requiredDependencies = version.dependencies.count { it.isRequired() },
                        )
                    }
            val gallery = gallery(packet.projectId)
            val page =
                fit(versions) { slice -> AddonVersionsPacket("addon_versions", packet.requestId, packet.projectId, slice, gallery) }
            send(player, page, AddonVersionsPacket.serializer())
        }
    }

    fun handleInstalled(
        player: BackendPlayer,
        data: String,
    ) {
        val packet = decode(AddonInstalledGetPacket.serializer(), data, player) ?: return
        runForRequest(player, packet.requestId) { env ->
            val list = installedList(env, refresh = packet.refresh && packet.offset == 0)
            val start = packet.offset.coerceAtMost(list.entries.size)
            val page =
                fit(list.entries.drop(start)) { slice ->
                    val next = start + slice.size
                    AddonInstalledPacket(
                        type = "addon_installed",
                        requestId = packet.requestId,
                        offset = start,
                        total = list.entries.size,
                        entries = slice,
                        nextOffset = next.takeIf { it < list.entries.size },
                        pendingChanges = pending.size,
                        notice = list.notice,
                    )
                }
            send(player, page, AddonInstalledPacket.serializer())
        }
    }

    fun handleAction(
        player: BackendPlayer,
        data: String,
    ) {
        val packet = decode(AddonActionPacket.serializer(), data, player) ?: return
        executor.execute {
            val message =
                try {
                    val env = environment() ?: fail("This server can't manage plugins or mods.")
                    if (!platform.config.addons.install) fail("Installing is turned off in Venus's config.yml (addons.install).")
                    when (packet.action) {
                        "install" -> install(env, packet.projectId ?: fail("Pick a project to install."), packet.versionId)
                        "update" -> update(env, packet.file ?: fail("Pick a file to update."))
                        else -> remove(env, packet.file ?: fail("Pick a file to remove."))
                    }.also {
                        installedCache = null
                        platform.logger.info("${player.name} used the Venus panel: ${packet.action} - $it")
                    }
                } catch (e: AddonFailure) {
                    sendResult(player, packet, success = false, e.message.orEmpty())
                    return@execute
                } catch (e: ModrinthException) {
                    sendResult(player, packet, success = false, e.message.orEmpty())
                    return@execute
                } catch (e: Exception) {
                    platform.logger.warning("Venus ${packet.action} failed for ${player.name}: $e")
                    sendResult(player, packet, success = false, "Something went wrong; the server log has the details.")
                    return@execute
                }
            sendResult(player, packet, success = true, message)
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    // ---- Actions ----

    private fun install(
        env: BackendAddonEnvironment,
        projectId: String,
        versionId: String?,
    ): String {
        val installed = installedJarsByProject(env)
        installed[projectId]?.let { fail("${it.name} is already installed (${it.fileName}). Use Update instead.") }
        val version =
            if (versionId != null) {
                api.version(versionId).also { if (it.projectId != projectId) fail("That version belongs to another project.") }
            } else {
                latestCompatible(env, projectId, strict = true)
                    ?: fail("No version of this works with ${env.loaders.first()} ${env.gameVersion}. Open it to pick a version.")
            }

        // The project and every required dependency that isn't installed yet, at most a handful.
        val plan = mutableListOf(version)
        val seen = mutableSetOf(projectId)
        var index = 0
        while (index < plan.size) {
            plan[index].dependencies.filter { it.isRequired() }.forEach { dependency ->
                val depProject = dependency.projectId ?: dependency.versionId?.let { api.version(it).projectId } ?: return@forEach
                if (depProject in seen || depProject in installed) return@forEach
                seen += depProject
                val depVersion =
                    dependency.versionId?.let(api::version)
                        ?: latestCompatible(env, depProject, strict = true)
                        ?: latestCompatible(env, depProject, strict = false)
                        ?: fail("It needs ${title(depProject)}, which has no version for ${env.loaders.first()}.")
                plan += depVersion
                if (plan.size > MAX_INSTALL_PLAN) fail("It needs more than ${MAX_INSTALL_PLAN - 1} other projects; install those first.")
            }
            index++
        }

        // Download and check everything before writing anything, so a bad file leaves the folder untouched.
        val downloads = plan.map { it to fetch(env, it, env.directory) }
        downloads.forEach { (_, download) -> write(download.bytes, env.directory.resolve(download.fileName)) }
        downloads.forEach { (_, download) -> pending[download.fileName] = "installed" }

        val main = downloads.first().second
        val deps = downloads.drop(1).map { (it, _) -> title(it.projectId) }
        val extra = if (deps.isEmpty()) "" else " with ${deps.joinToString()}"
        return clip("Installed ${title(projectId)} ${version.versionNumber}$extra as ${main.fileName}. Restart the server to load it.")
    }

    private fun update(
        env: BackendAddonEnvironment,
        fileName: String,
    ): String {
        val jar = jarNamed(env, fileName)
        val latest =
            api.latestByHash(listOf(jar.sha1), env.loaders, listOf(env.gameVersion))[jar.sha1]
                ?: fail("Modrinth has no newer version of ${jar.name} for ${env.gameVersion}.")
        if (latest.primaryFile()?.hashes?.get("sha1") == jar.sha1) fail("${jar.name} is already up to date.")
        val updateDirectory = env.updateDirectory
        if (updateDirectory != null) {
            // Paper swaps update/<name>.jar in for plugins/<name>.jar on the next start, even on Windows.
            val download = fetch(env, latest, updateDirectory, replacing = true)
            Files.createDirectories(updateDirectory)
            write(download.bytes, updateDirectory.resolve(jar.fileName))
            pending.putIfAbsent(jar.fileName, "updated")
            return clip("${jar.name} will update to ${latest.versionNumber} when the server restarts.")
        }
        val download = fetch(env, latest, env.directory, replacing = true)
        val target = env.directory.resolve(download.fileName)
        if (download.fileName != jar.fileName && Files.exists(target)) fail("${download.fileName} already exists in the folder.")
        val temp = env.directory.resolve(".${download.fileName}.venus-tmp")
        Files.write(temp, download.bytes)
        try {
            Files.delete(jar.file)
        } catch (e: IOException) {
            Files.deleteIfExists(temp)
            fail("${jar.name} is in use, so it can't be replaced while the server runs. Stop the server and replace ${jar.fileName}.")
        }
        move(temp, target)
        jarCache.remove(jar.fileName)
        val wasInstalled = pending.remove(jar.fileName) == "installed"
        pending[download.fileName] = if (wasInstalled) "installed" else "updated"
        return clip("Updated ${jar.name} to ${latest.versionNumber}. Restart the server to load it.")
    }

    private fun remove(
        env: BackendAddonEnvironment,
        fileName: String,
    ): String {
        val jar = jarNamed(env, fileName)
        if (isProtected(env, jar)) fail("Venus can't remove itself from the panel.")
        try {
            Files.delete(jar.file)
        } catch (e: IOException) {
            fail("${jar.name} is in use, so it can't be removed while the server runs. Stop the server and delete ${jar.fileName}.")
        }
        env.updateDirectory?.let { Files.deleteIfExists(it.resolve(jar.fileName)) }
        jarCache.remove(jar.fileName)
        // A jar installed this run was never loaded, so removing it leaves nothing to restart for.
        if (pending.remove(jar.fileName) != "installed") pending[jar.fileName] = "removed"
        return if (pending.containsKey(jar.fileName)) {
            clip("Removed ${jar.name}. It stays loaded until the server restarts.")
        } else {
            clip("Removed ${jar.name}.")
        }
    }

    // ---- Installed list ----

    private fun installedList(
        env: BackendAddonEnvironment,
        refresh: Boolean,
    ): InstalledList {
        if (!refresh) installedCache?.let { return it }
        if (refresh) hashLookups.clear()
        val jars = scan(env)
        var notice: String? = null
        val latest =
            try {
                lookUp(jars, refresh)
                val known = jars.filter { hashLookups[it.sha1]?.version != null }.map { it.sha1 }
                api.latestByHash(known, env.loaders, listOf(env.gameVersion))
            } catch (e: ModrinthException) {
                notice = "Couldn't check Modrinth for updates: ${e.message}"
                emptyMap()
            }
        val updateDirectory = env.updateDirectory
        val entries =
            jars.map { jar ->
                val projectId = hashLookups[jar.sha1]?.version?.projectId
                val update = latest[jar.sha1]?.takeIf { it.primaryFile()?.hashes?.get("sha1") != jar.sha1 }
                val waitingUpdate = updateDirectory != null && Files.isRegularFile(updateDirectory.resolve(jar.fileName))
                AddonInstalledEntryPacket(
                    file = jar.fileName,
                    name = jar.name.take(MAX_NAME),
                    version = jar.version.take(MAX_NAME),
                    projectId = projectId,
                    projectTitle = projectId?.let(projectTitles::get)?.take(MAX_NAME),
                    iconUrl = projectId?.let(projectIcons::get),
                    updateVersionId = if (waitingUpdate) null else update?.id,
                    updateVersion = if (waitingUpdate) null else update?.versionNumber?.take(MAX_NAME),
                    pending = pending[jar.fileName] ?: if (waitingUpdate) "updated" else null,
                    protected = isProtected(env, jar),
                )
            }
        return InstalledList(entries, notice).also { installedCache = it }
    }

    private fun installedProjectIds(
        env: BackendAddonEnvironment,
        refresh: Boolean,
    ): Set<String> =
        try {
            val jars = scan(env)
            lookUp(jars, refresh)
            jars.mapNotNullTo(mutableSetOf()) { hashLookups[it.sha1]?.version?.projectId }
        } catch (_: ModrinthException) {
            emptySet()
        }

    private fun installedJarsByProject(env: BackendAddonEnvironment): Map<String, AddonJar> {
        val jars = scan(env)
        lookUp(jars, refresh = false)
        return jars.mapNotNull { jar -> hashLookups[jar.sha1]?.version?.projectId?.let { it to jar } }.toMap()
    }

    /** Asks Modrinth about every jar it hasn't been asked about yet, and fetches the project titles. */
    private fun lookUp(
        jars: List<AddonJar>,
        refresh: Boolean,
    ) {
        val unknown = jars.map { it.sha1 }.filter { refresh || !hashLookups.containsKey(it) }.distinct()
        if (unknown.isNotEmpty()) {
            val found = api.versionsByHash(unknown)
            unknown.forEach { hashLookups[it] = Lookup(found[it]) }
        }
        val missingTitles =
            jars
                .mapNotNull { hashLookups[it.sha1]?.version?.projectId }
                .filter { !projectTitles.containsKey(it) }
                .distinct()
        if (missingTitles.isNotEmpty()) {
            api.projects(missingTitles).forEach { project ->
                projectTitles[project.id] = project.title
                project.iconUrl?.takeIf(::isModrinthImageUrl)?.let { projectIcons[project.id] = it }
            }
        }
    }

    private fun scan(env: BackendAddonEnvironment): List<AddonJar> {
        val files = AddonJars.list(env.directory)
        val names = files.mapTo(mutableSetOf()) { it.fileName.toString() }
        jarCache.keys.retainAll(names)
        return files.mapNotNull { file ->
            val name = file.fileName.toString()
            val cached = jarCache[name]
            val fresh =
                cached?.takeIf {
                    runCatching { it.size == Files.size(file) && it.modifiedAt == Files.getLastModifiedTime(file).toMillis() }
                        .getOrDefault(false)
                }
            fresh ?: runCatching { AddonJars.read(file) }
                .onFailure { platform.logger.warning("Venus couldn't read $name: ${it.message}") }
                .getOrNull()
                ?.also { jarCache[name] = it }
        }
    }

    private fun jarNamed(
        env: BackendAddonEnvironment,
        fileName: String,
    ): AddonJar {
        if (!AddonJars.isSafeFileName(fileName)) fail("That isn't a jar in the ${folderName(env)} folder.")
        val file = env.directory.resolve(fileName)
        if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            fail("$fileName isn't in the ${folderName(env)} folder any more.")
        }
        return AddonJars.read(file).also { jarCache[fileName] = it }
    }

    private fun isProtected(
        env: BackendAddonEnvironment,
        jar: AddonJar,
    ): Boolean {
        val self = env.selfFile?.let { runCatching { it.toAbsolutePath().normalize() }.getOrNull() }
        return jar.id.equals("venus", ignoreCase = true) || (self != null && self == jar.file.toAbsolutePath().normalize())
    }

    // ---- Modrinth helpers ----

    private fun facets(
        env: BackendAddonEnvironment,
        allVersions: Boolean,
    ): List<List<String>> =
        buildList {
            if (env.kind == BackendAddonKind.MOD) {
                add(listOf("project_type:mod"))
                // Client-only mods do nothing on a server, and some crash it.
                add(listOf("server_side:required", "server_side:optional"))
            }
            add(env.loaders.map { "categories:$it" })
            if (!allVersions) add(listOf("versions:${env.gameVersion}"))
        }

    private fun latestCompatible(
        env: BackendAddonEnvironment,
        projectId: String,
        strict: Boolean,
    ): ModrinthVersion? {
        val versions =
            api
                .projectVersions(projectId, env.loaders, if (strict) listOf(env.gameVersion) else emptyList())
                .filter { it.primaryFile()?.filename?.endsWith(".jar") == true }
        return versions.firstOrNull { it.versionType == "release" } ?: versions.firstOrNull()
    }

    /** The project's gallery for the detail view; empty when Modrinth can't be asked, since versions matter more. */
    private fun gallery(projectId: String): List<AddonGalleryImagePacket> =
        runCatching {
            api
                .projects(listOf(projectId))
                .firstOrNull()
                ?.gallery
                .orEmpty()
        }.getOrDefault(emptyList())
            .filter { isModrinthImageUrl(it.url) }
            .sortedWith(compareByDescending<ModrinthGalleryImage> { it.featured }.thenBy { it.ordering })
            .take(MAX_ADDON_GALLERY_IMAGES)
            .map { AddonGalleryImagePacket(it.url, it.title.orEmpty().take(MAX_NAME)) }

    private fun title(projectId: String): String =
        projectTitles[projectId] ?: runCatching { api.projects(listOf(projectId)).firstOrNull()?.title }
            .getOrNull()
            ?.also { projectTitles[projectId] = it }
            ?: projectId

    private fun fetch(
        env: BackendAddonEnvironment,
        version: ModrinthVersion,
        directory: Path,
        replacing: Boolean = false,
    ): Download {
        val file = version.primaryFile() ?: fail("That version has no file to download.")
        if (!AddonJars.isSafeFileName(file.filename)) fail("Venus won't install a file named ${file.filename.take(60)}.")
        val uri = runCatching { URI.create(file.url) }.getOrNull()
        if (uri?.scheme != "https" || uri.host != DOWNLOAD_HOST) fail("Venus only downloads from $DOWNLOAD_HOST.")
        if (!replacing && Files.exists(directory.resolve(file.filename))) {
            fail("${file.filename} is already in the ${folderName(env)} folder.")
        }
        if (file.size > MAX_DOWNLOAD_BYTES) fail("${file.filename} is too big (${file.size / (1024 * 1024)} MB).")
        val store = Files.getFileStore(if (Files.isDirectory(directory)) directory else env.directory)
        if (store.usableSpace - file.size < platform.config.files.reservedFreeBytes) {
            fail("There isn't enough free disk space for ${file.filename}.")
        }
        val expected = file.hashes["sha512"] ?: fail("Modrinth didn't give a checksum for ${file.filename}.")
        val bytes = api.download(file.url, MAX_DOWNLOAD_BYTES)
        if (!AddonJars.hex("SHA-512", bytes).equals(expected, ignoreCase = true)) {
            fail("${file.filename} didn't match its checksum, so it wasn't installed.")
        }
        return Download(file.filename, bytes)
    }

    private fun write(
        bytes: ByteArray,
        target: Path,
    ) {
        val temp = target.resolveSibling(".${target.fileName}.venus-tmp")
        Files.write(temp, bytes)
        move(temp, target)
    }

    private fun move(
        from: Path,
        to: Path,
    ) {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun shownCategories(
        env: BackendAddonEnvironment,
        categories: List<String>,
    ): List<String> = categories.filter { it !in env.loaders && it !in LOADER_TAGS }.take(MAX_CATEGORIES)

    private fun folderName(env: BackendAddonEnvironment): String = env.directory.fileName?.toString() ?: env.kind.id + "s"

    private fun ModrinthDependency.isRequired(): Boolean = dependencyType == "required" && (projectId != null || versionId != null)

    // ---- Plumbing ----

    private fun environment(): BackendAddonEnvironment? =
        runCatching { platform.addons() }
            .onFailure { platform.logger.warning("Venus couldn't find the plugins or mods folder: ${it.message}") }
            .getOrNull()

    private fun runForRequest(
        player: BackendPlayer,
        requestId: String,
        work: (BackendAddonEnvironment) -> Unit,
    ) {
        executor.execute {
            try {
                val env = environment() ?: fail("This server can't manage plugins or mods.")
                work(env)
            } catch (e: AddonFailure) {
                sendError(player, requestId, e.message.orEmpty())
            } catch (e: ModrinthException) {
                sendError(player, requestId, e.message.orEmpty())
            } catch (e: Exception) {
                platform.logger.warning("Venus plugins/mods request failed for ${player.name}: $e")
                sendError(player, requestId, "Something went wrong; the server log has the details.")
            }
        }
    }

    /** The longest prefix of [items] whose packet still fits in one Venus payload. */
    private inline fun <T, reified P> fit(
        items: List<T>,
        build: (List<T>) -> P,
    ): P {
        var count = items.size
        while (count > 0) {
            val packet = build(items.subList(0, count))
            if (json.encodeToString(packet).toByteArray(Charsets.UTF_8).size <= MAX_PACKET_SIZE) return packet
            count = (count * 3) / 4
        }
        return build(emptyList())
    }

    private fun sendResult(
        player: BackendPlayer,
        packet: AddonActionPacket,
        success: Boolean,
        message: String,
    ) {
        send(
            player,
            AddonActionResultPacket("addon_action_result", packet.requestId, packet.action, success, clip(message), pending.size),
            AddonActionResultPacket.serializer(),
        )
    }

    private fun sendError(
        player: BackendPlayer,
        requestId: String,
        message: String,
    ) {
        send(player, AddonErrorPacket("addon_error", requestId, clip(message)), AddonErrorPacket.serializer())
    }

    private fun <T> send(
        player: BackendPlayer,
        packet: T,
        serializer: KSerializer<T>,
    ) {
        if (!sessionManager.isActive(player.uuid)) return
        platform.sendData(player, json.encodeToString(serializer, packet))
    }

    private fun <T> decode(
        serializer: KSerializer<T>,
        data: String,
        player: BackendPlayer,
    ): T? =
        try {
            json.decodeFromString(serializer, data)
        } catch (e: Exception) {
            platform.logger.warning("Invalid plugins/mods packet from ${player.name}: ${e.message}")
            null
        }

    private fun clip(message: String): String =
        if (message.length <= MAX_ACTION_MESSAGE_LENGTH) message else message.take(MAX_ACTION_MESSAGE_LENGTH - 3) + "..."

    private class Lookup(
        val version: ModrinthVersion?,
    )

    private class Download(
        val fileName: String,
        val bytes: ByteArray,
    )

    private class InstalledList(
        val entries: List<AddonInstalledEntryPacket>,
        val notice: String?,
    )

    companion object {
        val USER_AGENT: String =
            "ilgax/Venus/${BackendAddonsHandler::class.java.`package`?.implementationVersion ?: "dev"} (github.com/ilgax/Venus)"
        const val DOWNLOAD_HOST = "cdn.modrinth.com"
        const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024
        private const val MAX_VERSIONS = 15
        private const val MAX_GAME_VERSIONS = 4
        private const val MAX_CATEGORIES = 3
        private const val MAX_INSTALL_PLAN = 6
        private const val MAX_NAME = 64
        private val LOADER_TAGS = setOf("paper", "spigot", "bukkit", "purpur", "folia", "fabric", "quilt", "forge", "neoforge", "velocity")
    }
}

private class AddonFailure(
    message: String,
) : RuntimeException(message)

private fun fail(message: String): Nothing = throw AddonFailure(message)
