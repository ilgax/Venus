package dev.ilgax.venus.backend

import dev.ilgax.venus.auth.SessionManager
import dev.ilgax.venus.protocol.AddonActionPacket
import dev.ilgax.venus.protocol.AddonActionResultPacket
import dev.ilgax.venus.protocol.AddonInfoGetPacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledGetPacket
import dev.ilgax.venus.protocol.AddonInstalledPacket
import dev.ilgax.venus.protocol.AddonSearchPacket
import dev.ilgax.venus.protocol.AddonSearchResultPacket
import dev.ilgax.venus.protocol.AddonVersionsGetPacket
import dev.ilgax.venus.protocol.AddonVersionsPacket
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPairGenerator
import java.util.UUID
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendAddonsHandlerTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val player = BackendPlayer(UUID.randomUUID(), "Admin")
    private val sent = mutableListOf<String>()
    private lateinit var dir: Path
    private lateinit var plugins: Path
    private lateinit var platform: BackendPlatform
    private lateinit var sessions: SessionManager
    private lateinit var api: FakeModrinth
    private lateinit var hangar: FakeHangar
    private var install = true
    private var updateDirectory: Path? = null

    @BeforeTest
    fun setup() {
        dir = createTempDirectory("venus-addons-test")
        plugins = Files.createDirectories(dir.resolve("plugins"))
        api = FakeModrinth()
        hangar = FakeHangar()
        sessions = SessionManager().apply { activate(player.uuid, KeyPairGenerator.getInstance("Ed25519").generateKeyPair().public) }
        platform = mockk(relaxed = true)
        every { platform.config } answers {
            BackendConfig(files = BackendFileConfig(reservedFreeBytes = 0), addons = BackendAddonConfig(install))
        }
        every { platform.addons() } answers {
            BackendAddonEnvironment(
                kind = BackendAddonKind.PLUGIN,
                loaders = listOf("paper", "spigot", "bukkit"),
                gameVersion = "26.3",
                directory = plugins,
                updateDirectory = updateDirectory,
            )
        }
        every { platform.sendData(any(), any()) } answers {
            sent += secondArg<String>()
            Unit
        }
    }

    @AfterTest
    fun teardown() {
        dir.toFile().deleteRecursively()
    }

    private fun handler() = BackendAddonsHandler(platform, json, sessions, api, hangar, DirectExecutor())

    @Test
    fun `install checks the download and brings its required dependency`() {
        val lib = api.publish("lib", "Lib", "1.0", jar("Lib", "1.0"))
        api.publish("main", "Main", "2.0", jar("Main", "2.0"), dependsOn = lib)

        handler().handleAction(player, action("install", projectId = "main"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertTrue(result.success, result.message)
        assertTrue(Files.exists(plugins.resolve("Main-2.0.jar")))
        assertTrue(Files.exists(plugins.resolve("Lib-1.0.jar")))
        assertEquals(2, result.pendingChanges)
        assertTrue("Lib" in result.message)
    }

    @Test
    fun `install skips a dependency that is already installed`() {
        val lib = api.publish("lib", "Lib", "1.0", jar("Lib", "1.0"))
        api.publish("main", "Main", "2.0", jar("Main", "2.0"), dependsOn = lib)
        Files.write(plugins.resolve("Lib-1.0.jar"), api.bytes.getValue(lib))

        handler().handleAction(player, action("install", projectId = "main"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertTrue(result.success, result.message)
        assertEquals(1, result.pendingChanges)
    }

    @Test
    fun `install refuses a file that doesn't match its checksum`() {
        val version = api.publish("main", "Main", "2.0", jar("Main", "2.0"))
        api.bytes[version] = jar("Tampered", "6.6")

        handler().handleAction(player, action("install", projectId = "main"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertFalse(result.success)
        assertTrue("checksum" in result.message)
        assertEquals(0, Files.list(plugins).use { it.count() })
    }

    @Test
    fun `install refuses downloads from anywhere but Modrinth's CDN`() {
        val version = api.publish("main", "Main", "2.0", jar("Main", "2.0"))
        val original = api.versions.getValue(version)
        api.versions[version] = original.copy(files = original.files.map { it.copy(url = "https://evil.example/x.jar") })

        handler().handleAction(player, action("install", projectId = "main"))

        assertFalse(json.decodeFromString<AddonActionResultPacket>(sent.single()).success)
        assertEquals(0, Files.list(plugins).use { it.count() })
    }

    @Test
    fun `actions fail when installing is turned off`() {
        install = false
        api.publish("main", "Main", "2.0", jar("Main", "2.0"))

        handler().handleAction(player, action("install", projectId = "main"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertFalse(result.success)
        assertTrue("addons.install" in result.message)
    }

    @Test
    fun `remove refuses Venus itself and deletes other jars`() {
        Files.write(plugins.resolve("Venus.jar"), jar("Venus", "0.3.0"))
        Files.write(plugins.resolve("Other.jar"), jar("Other", "1.0"))
        val handler = handler()

        handler.handleAction(player, action("remove", file = "Venus.jar"))
        handler.handleAction(player, action("remove", file = "Other.jar"))

        val (venus, other) = sent.map { json.decodeFromString<AddonActionResultPacket>(it) }
        assertFalse(venus.success)
        assertTrue(other.success, other.message)
        assertTrue(Files.exists(plugins.resolve("Venus.jar")))
        assertFalse(Files.exists(plugins.resolve("Other.jar")))
        assertEquals(1, other.pendingChanges)
    }

    @Test
    fun `remove rejects paths outside the folder`() {
        Files.write(dir.resolve("secret.jar"), jar("Secret", "1"))

        handler().handleAction(player, action("remove", file = "../secret.jar"))

        assertFalse(json.decodeFromString<AddonActionResultPacket>(sent.single()).success)
        assertTrue(Files.exists(dir.resolve("secret.jar")))
    }

    @Test
    fun `installed list names Modrinth projects and offers updates`() {
        val old = api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main-1.0.jar"), api.bytes.getValue(old))
        Files.write(plugins.resolve("Local.jar"), jar("Local", "3.1"))
        api.publish("main", "Main", "2.0", jar("Main", "2.0"))

        handler().handleInstalled(player, installed())

        val packet = json.decodeFromString<AddonInstalledPacket>(sent.single())
        val main = packet.entries.single { it.file == "Main-1.0.jar" }
        assertEquals("Main", main.projectTitle)
        assertEquals("2.0", main.updateVersion)
        val local = packet.entries.single { it.file == "Local.jar" }
        assertEquals("Local", local.name)
        assertEquals("3.1", local.version)
        assertNull(local.projectId)
    }

    @Test
    fun `installed list still works when Modrinth is down`() {
        Files.write(plugins.resolve("Local.jar"), jar("Local", "3.1"))
        api.down = true

        handler().handleInstalled(player, installed())

        val packet = json.decodeFromString<AddonInstalledPacket>(sent.single())
        assertEquals(listOf("Local.jar"), packet.entries.map { it.file })
        assertTrue(packet.notice != null)
    }

    @Test
    fun `update on Paper goes through the update folder`() {
        updateDirectory = plugins.resolve("update")
        val old = api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main.jar"), api.bytes.getValue(old))
        val new = api.publish("main", "Main", "2.0", jar("Main", "2.0"))

        handler().handleAction(player, action("update", file = "Main.jar"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertTrue(result.success, result.message)
        assertTrue(Files.readAllBytes(plugins.resolve("update/Main.jar")).contentEquals(api.bytes.getValue(new)))
        assertTrue(Files.readAllBytes(plugins.resolve("Main.jar")).contentEquals(api.bytes.getValue(old)))
    }

    @Test
    fun `update on Fabric replaces the jar in place`() {
        val old = api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main-1.0.jar"), api.bytes.getValue(old))
        api.publish("main", "Main", "2.0", jar("Main", "2.0"))

        handler().handleAction(player, action("update", file = "Main-1.0.jar"))

        assertTrue(json.decodeFromString<AddonActionResultPacket>(sent.single()).success)
        assertFalse(Files.exists(plugins.resolve("Main-1.0.jar")))
        assertTrue(Files.exists(plugins.resolve("Main-2.0.jar")))
    }

    @Test
    fun `search filters by loader and version and marks installed projects`() {
        val old = api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main-1.0.jar"), api.bytes.getValue(old))

        handler().handleSearch(player, json.encodeToString(AddonSearchPacket.serializer(), AddonSearchPacket("addon_search", "s1", "main")))

        val packet = json.decodeFromString<AddonSearchResultPacket>(sent.single())
        assertTrue(packet.hits.single().installed)
        assertEquals(listOf(listOf("categories:paper", "categories:spigot", "categories:bukkit"), listOf("versions:26.3")), api.lastFacets)
    }

    @Test
    fun `versions carry the gallery from Modrinth's CDN only, featured first`() {
        api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        api.gallery =
            listOf(
                ModrinthGalleryImage("https://cdn.modrinth.com/data/main/images/b.webp", "Second", ordering = 2),
                ModrinthGalleryImage("https://evil.example/x.webp", "Elsewhere", ordering = 0),
                ModrinthGalleryImage("https://cdn.modrinth.com/data/main/images/a.webp", "Hero", featured = true, ordering = 5),
            )

        handler().handleVersions(
            player,
            json.encodeToString(AddonVersionsGetPacket.serializer(), AddonVersionsGetPacket("addon_versions_get", "v1", "main")),
        )

        val packet = json.decodeFromString<AddonVersionsPacket>(sent.single())
        assertEquals(listOf("Hero", "Second"), packet.gallery.map { it.title })
        assertEquals(1, packet.versions.size)
    }

    @Test
    fun `installed list carries the project icon`() {
        val old = api.publish("main", "Main", "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main-1.0.jar"), api.bytes.getValue(old))

        handler().handleInstalled(player, installed())

        val entry = json.decodeFromString<AddonInstalledPacket>(sent.single()).entries.single()
        assertEquals("https://cdn.modrinth.com/data/main/icon.webp", entry.iconUrl)
    }

    @Test
    fun `info offers Hangar on Paper`() {
        handler().handleInfo(player, json.encodeToString(AddonInfoGetPacket.serializer(), AddonInfoGetPacket("addon_info_get", "n1")))

        assertEquals(listOf("modrinth", "hangar"), json.decodeFromString<AddonInfoPacket>(sent.single()).sources)
    }

    @Test
    fun `Hangar search asks for Paper and the server version and marks installed plugins`() {
        val bytes = hangar.publish("Essentials", 1, "2.0", jar("Essentials", "2.0"))
        Files.write(plugins.resolve("Essentials.jar"), bytes)
        hangar.publish("Other", 2, "1.0", jar("Other", "1.0"))

        handler().handleSearch(player, search("", sort = "downloads", source = "hangar"))

        val packet = json.decodeFromString<AddonSearchResultPacket>(sent.single())
        assertEquals(listOf("Essentials" to true, "Other" to false), packet.hits.map { it.projectId to it.installed })
        assertTrue(packet.hits.all { it.source == "hangar" })
        assertEquals(listOf("PAPER", "26.3", "-downloads"), hangar.lastSearch)
    }

    @Test
    fun `Hangar install checks SHA-256 and brings a required Hangar dependency`() {
        hangar.publish("Lib", 7, "1.0", jar("Lib", "1.0"))
        hangar.publish("Main", 8, "3.0", jar("Main", "3.0"), dependencies = listOf(HangarDependency("Lib", projectId = 7, required = true)))

        handler().handleAction(player, action("install", projectId = "Main", source = "hangar"))

        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertTrue(result.success, result.message)
        assertTrue(Files.exists(plugins.resolve("Main-3.0.jar")))
        assertTrue(Files.exists(plugins.resolve("Lib-1.0.jar")))
    }

    @Test
    fun `Hangar install refuses a file that doesn't match its checksum`() {
        hangar.publish("Main", 8, "3.0", jar("Main", "3.0"))
        hangar.corrupt = true

        handler().handleAction(player, action("install", projectId = "Main", source = "hangar"))

        assertFalse(json.decodeFromString<AddonActionResultPacket>(sent.single()).success)
        assertFalse(Files.exists(plugins.resolve("Main-3.0.jar")))
    }

    @Test
    fun `Hangar versions hosted elsewhere say where and can't be installed`() {
        hangar.publish("Main", 8, "3.0", jar("Main", "3.0"), external = "https://github.com/someone/main/releases")

        handler().handleVersions(
            player,
            json.encodeToString(
                AddonVersionsGetPacket.serializer(),
                AddonVersionsGetPacket("addon_versions_get", "v1", "Main", source = "hangar"),
            ),
        )
        assertEquals(
            "github.com",
            json
                .decodeFromString<AddonVersionsPacket>(sent.removeAt(0))
                .versions
                .single()
                .externalHost,
        )

        handler().handleAction(player, action("install", projectId = "Main", versionId = "3.0", source = "hangar"))
        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertFalse(result.success)
        assertTrue("github.com" in result.message, result.message)
    }

    @Test
    fun `installed list recognizes Hangar jars and updates them through the update folder`() {
        updateDirectory = plugins.resolve("update")
        val old = hangar.publish("Main", 8, "1.0", jar("Main", "1.0"))
        Files.write(plugins.resolve("Main.jar"), old)
        val new = hangar.publish("Main", 8, "2.0", jar("Main", "2.0"))

        handler().handleInstalled(player, installed())
        val entry = json.decodeFromString<AddonInstalledPacket>(sent.removeAt(0)).entries.single()
        assertEquals("hangar", entry.source)
        assertEquals("Main", entry.projectId)
        assertEquals("2.0", entry.updateVersion)

        handler().handleAction(player, action("update", file = "Main.jar"))
        val result = json.decodeFromString<AddonActionResultPacket>(sent.single())
        assertTrue(result.success, result.message)
        assertTrue(Files.readAllBytes(plugins.resolve("update/Main.jar")).contentEquals(new))
    }

    @Test
    fun `nothing is sent once the session has ended`() {
        sessions.deactivate(player.uuid)

        handler().handleInstalled(player, installed())

        assertTrue(sent.isEmpty())
    }

    private fun action(
        action: String,
        projectId: String? = null,
        file: String? = null,
        versionId: String? = null,
        source: String = "modrinth",
    ) = json.encodeToString(
        AddonActionPacket.serializer(),
        AddonActionPacket("addon_action", "a-${sent.size}", action, projectId, versionId, file, source),
    )

    private fun search(
        query: String,
        sort: String = "relevance",
        source: String = "modrinth",
    ) = json.encodeToString(
        AddonSearchPacket.serializer(),
        AddonSearchPacket("addon_search", "s-${sent.size}", query, sort, source = source),
    )

    private fun installed() =
        json.encodeToString(AddonInstalledGetPacket.serializer(), AddonInstalledGetPacket("addon_installed_get", "i1"))

    private fun jar(
        name: String,
        version: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("plugin.yml"))
            zip.write("name: $name\nversion: '$version'\nmain: x.Main\n".toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private class DirectExecutor : AbstractExecutorService() {
        override fun execute(command: Runnable) = command.run()

        override fun shutdown() = Unit

        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

        override fun isShutdown() = false

        override fun isTerminated() = false

        override fun awaitTermination(
            timeout: Long,
            unit: TimeUnit,
        ) = true
    }

    /** Modrinth in memory: projects with versions, newest first. */
    private class FakeModrinth : ModrinthApi {
        val versions = linkedMapOf<String, ModrinthVersion>()
        val bytes = mutableMapOf<String, ByteArray>()
        val titles = mutableMapOf<String, String>()
        var gallery = emptyList<ModrinthGalleryImage>()
        var lastFacets: List<List<String>> = emptyList()
        var down = false

        fun publish(
            projectId: String,
            title: String,
            number: String,
            content: ByteArray,
            dependsOn: String? = null,
        ): String {
            val id = "$projectId-$number".replace('.', '_')
            titles[projectId] = title
            bytes[id] = content
            versions[id] =
                ModrinthVersion(
                    id = id,
                    projectId = projectId,
                    versionNumber = number,
                    files =
                        listOf(
                            ModrinthFile(
                                url = "https://cdn.modrinth.com/data/$projectId/$id.jar",
                                filename = "$title-$number.jar",
                                size = content.size.toLong(),
                                primary = true,
                                hashes = mapOf("sha1" to AddonJars.hex("SHA-1", content), "sha512" to AddonJars.hex("SHA-512", content)),
                            ),
                        ),
                    dependencies = listOfNotNull(dependsOn?.let { ModrinthDependency(versionId = it, dependencyType = "required") }),
                )
            return id
        }

        private fun check() {
            if (down) throw ModrinthException("Could not reach Modrinth: offline")
        }

        override fun search(
            query: String,
            facets: List<List<String>>,
            sort: String,
            offset: Int,
            limit: Int,
        ): ModrinthSearchResult {
            check()
            lastFacets = facets
            val hits = titles.filter { it.value.contains(query, ignoreCase = true) }.map { ModrinthSearchHit(it.key, it.key, it.value) }
            return ModrinthSearchResult(hits, offset, limit, hits.size)
        }

        override fun projectVersions(
            projectId: String,
            loaders: List<String>,
            gameVersions: List<String>,
        ): List<ModrinthVersion> {
            check()
            return versions.values.filter { it.projectId == projectId }.reversed()
        }

        override fun version(versionId: String): ModrinthVersion {
            check()
            return versions[versionId] ?: throw ModrinthException("Modrinth doesn't have that project or version.")
        }

        override fun versionsByHash(sha1: List<String>): Map<String, ModrinthVersion> {
            check()
            return sha1
                .mapNotNull { hash -> versions.values.firstOrNull { it.files.first().hashes["sha1"] == hash }?.let { hash to it } }
                .toMap()
        }

        override fun latestByHash(
            sha1: List<String>,
            loaders: List<String>,
            gameVersions: List<String>,
        ): Map<String, ModrinthVersion> {
            check()
            return versionsByHash(sha1).mapValues { (_, v) -> projectVersions(v.projectId, loaders, gameVersions).first() }
        }

        override fun projects(ids: List<String>): List<ModrinthProject> {
            check()
            return ids.mapNotNull { id ->
                titles[id]?.let { ModrinthProject(id, id, it, iconUrl = "https://cdn.modrinth.com/data/$id/icon.webp", gallery = gallery) }
            }
        }

        override fun download(
            url: String,
            maxBytes: Long,
        ): ByteArray {
            check()
            val id = url.substringAfterLast('/').removeSuffix(".jar")
            return bytes.getValue(id)
        }
    }

    /** Hangar in memory: projects by slug, versions newest first. */
    private class FakeHangar : HangarApi {
        val projects = linkedMapOf<String, HangarProject>()
        val versions = mutableMapOf<String, MutableList<HangarVersion>>()
        val bytes = mutableMapOf<String, ByteArray>()
        var corrupt = false
        var lastSearch: List<String?> = emptyList()

        fun publish(
            slug: String,
            id: Long,
            number: String,
            content: ByteArray,
            dependencies: List<HangarDependency> = emptyList(),
            external: String? = null,
        ): ByteArray {
            projects.getOrPut(slug) { HangarProject(id, slug, HangarNamespace("someone", slug)) }
            val url = "https://hangarcdn.papermc.io/plugins/someone/$slug/versions/$number/PAPER/$slug-$number.jar"
            val download =
                if (external != null) {
                    HangarDownload(externalUrl = external)
                } else {
                    HangarDownload(
                        HangarFileInfo("$slug-$number.jar", content.size.toLong(), AddonJars.hex("SHA-256", content)),
                        downloadUrl = url,
                    )
                }
            val version =
                HangarVersion(
                    name = number,
                    channel = HangarChannel("Release"),
                    downloads = mapOf("PAPER" to download),
                    pluginDependencies = mapOf("PAPER" to dependencies),
                    platformDependencies = mapOf("PAPER" to listOf("26.3")),
                )
            versions.getOrPut(slug) { mutableListOf() }.add(0, version)
            bytes[url] = content
            return content
        }

        override fun search(
            query: String,
            platform: String,
            gameVersion: String?,
            sort: String?,
            offset: Int,
            limit: Int,
        ): HangarProjectPage {
            lastSearch = listOf(platform, gameVersion, sort)
            val hits = projects.values.filter { it.name.contains(query, ignoreCase = true) }
            return HangarProjectPage(HangarPagination(limit, offset, hits.size), hits)
        }

        override fun project(slugOrId: String): HangarProject =
            projects[slugOrId] ?: projects.values.firstOrNull { it.id.toString() == slugOrId } ?: throw HangarException("not found")

        override fun versions(
            slugOrId: String,
            platform: String,
            gameVersion: String?,
            limit: Int,
        ): List<HangarVersion> = versions[project(slugOrId).namespace.slug].orEmpty().take(limit)

        override fun version(
            slugOrId: String,
            name: String,
        ): HangarVersion = versions(slugOrId, "PAPER", null, 25).firstOrNull { it.name == name } ?: throw HangarException("not found")

        override fun projectByHash(sha256: String): HangarProject? =
            versions.entries
                .firstOrNull { (_, list) -> list.any { it.downloads["PAPER"]?.fileInfo?.sha256Hash == sha256 } }
                ?.let { projects[it.key] }

        override fun download(
            url: String,
            maxBytes: Long,
        ): ByteArray {
            val content = bytes[url] ?: throw HangarException("not found")
            return if (corrupt) content + 1 else content
        }
    }
}
