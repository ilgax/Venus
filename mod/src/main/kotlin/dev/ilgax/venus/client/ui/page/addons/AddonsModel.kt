package dev.ilgax.venus.client.ui.page.addons

import dev.ilgax.venus.client.ui.compose.ui.SortColumn
import dev.ilgax.venus.client.ui.compose.ui.TableSort
import dev.ilgax.venus.client.ui.core.Space
import dev.ilgax.venus.protocol.ADDON_SOURCE_HANGAR
import dev.ilgax.venus.protocol.AddonGalleryImagePacket
import dev.ilgax.venus.protocol.AddonInfoPacket
import dev.ilgax.venus.protocol.AddonInstalledEntryPacket
import dev.ilgax.venus.protocol.AddonVersionPacket
import dev.ilgax.venus.state.AddonInstalledView
import dev.ilgax.venus.state.AddonSearchView
import dev.ilgax.venus.state.AddonVersionsView
import java.util.Locale

/** The two lists of the Plugins / Mods page. */
enum class AddonsTab(
    val label: String,
) {
    BROWSE("Browse"),
    INSTALLED("Installed"),
}

/**
 * The Plugins / Mods page's decisions that need no screen: wording, sorting, which jars match a
 * search, how a project's gallery fits its strip and how long text wraps. Both the classic and
 * the Compose Addons page use it, so they stay in step.
 */
object AddonsModel {
    /** How long the search box has to rest before typing starts a new search. */
    const val SEARCH_DEBOUNCE_MS = 350L

    /** How long the page waits for the server's info before it says the server's Venus lacks this page. */
    const val INFO_TIMEOUT_MS = 6_000L

    /** Lines of a project's description the detail card shows. */
    const val MAX_DESCRIPTION_LINES = 3

    /** Width of one gallery thumbnail. */
    const val GALLERY_W = 96

    /** Height of one gallery thumbnail. */
    const val GALLERY_H = 54
    const val GALLERY_GAP = Space.SM
    const val GALLERY_ARROW_W = 16

    /** Room the detail card needs below the description to show the gallery and still list versions. */
    const val GALLERY_MIN_SPACE = 170

    /** Pixels the detail card keeps above its description for the project's title block. */
    private const val DETAIL_HEAD_HEIGHT = 64

    /** The sort orders Modrinth and Hangar understand, in the order the Sort menu lists them. */
    val SORTS = listOf("relevance", "downloads", "follows", "newest", "updated")
    val SORT_LABELS =
        mapOf(
            "relevance" to "Relevance",
            "downloads" to "Downloads",
            "follows" to "Follows",
            "newest" to "Newest",
            "updated" to "Updated",
        )

    /** 1234 as "1.2k", 2500000 as "2.5M". */
    fun formatCount(value: Long): String =
        when {
            value >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", value / 1_000_000.0)
            value >= 1_000 -> String.format(Locale.ROOT, "%.1fk", value / 1_000.0)
            else -> value.toString()
        }

    fun formatBytes(bytes: Long): String =
        when {
            bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> "${bytes / 1024} KB"
            else -> "$bytes B"
        }

    /** "Hangar" or "Modrinth". */
    fun sourceName(id: String): String = if (id == ADDON_SOURCE_HANGAR) "Hangar" else "Modrinth"

    /** "plugin" (Paper) or "mod" (Fabric), as the server's [kind] says; "plugins" and "mods" when [plural]. */
    fun noun(
        kind: String?,
        plural: Boolean,
    ): String {
        val base = if (kind == "mod") "mod" else "plugin"
        return if (plural) "${base}s" else base
    }

    val INSTALLED_NAME = SortColumn("name", "Name")
    val INSTALLED_UPDATES = SortColumn("updates", "Updates", startAscending = false)
    val INSTALLED_DEFAULT_SORT = TableSort(INSTALLED_NAME.key, true)

    /** The installed jars in [sort]'s order: by name, or the ones with an update first. */
    fun sortInstalled(
        entries: List<AddonInstalledEntryPacket>,
        sort: TableSort,
    ): List<AddonInstalledEntryPacket> {
        val byName = compareBy<AddonInstalledEntryPacket, String>(String.CASE_INSENSITIVE_ORDER) { it.projectTitle ?: it.name }
        val primary: Comparator<AddonInstalledEntryPacket> =
            if (sort.column == INSTALLED_UPDATES.key) compareBy { it.updateVersionId != null } else byName
        val ordered = if (sort.ascending) primary else primary.reversed()
        return entries.sortedWith(ordered.then(byName))
    }

    fun sortLabel(sort: String): String = "Sort: ${SORT_LABELS[sort] ?: sort}"

    /** The label of a version filter's choice: every version, or only the server's. */
    fun versionFilterLabel(
        allVersions: Boolean,
        gameVersion: String?,
    ): String = if (allVersions) "All versions" else "${gameVersion ?: ""} only"

    /** The tab labels; Installed carries the number of jars once there are some. */
    fun tabLabels(installedCount: Int): List<String> =
        listOf(AddonsTab.BROWSE.label, if (installedCount > 0) "Installed ($installedCount)" else AddonsTab.INSTALLED.label)

    /** The banner that reminds the user a restart applies [pending] changes; null when there are none. */
    fun restartLabel(pending: Int): String? =
        when {
            pending == 1 -> "1 change applies after a restart"
            pending > 1 -> "$pending changes apply after a restart"
            else -> null
        }

    /** The chip on an installed jar whose [pending] change waits for a restart. */
    fun pendingLabel(pending: String?): String? =
        when (pending) {
            "installed" -> "Loads on restart"
            "updated" -> "Updates on restart"
            "removed" -> "Removed on restart"
            else -> null
        }

    /** "release" becomes "Release". */
    fun channelLabel(channel: String): String = channel.replaceFirstChar { it.uppercase() }

    /** "game-mechanics" becomes "Game mechanics". */
    fun categoryLabel(category: String): String = category.replace('-', ' ').replaceFirstChar { it.uppercase() }

    // ---- Captions ----

    /** The line under the search box: what is browsed, what is installed, or why installing is off. */
    fun statusCaption(
        info: AddonInfoPacket,
        tab: AddonsTab,
        search: AddonSearchView,
        installed: AddonInstalledView,
        source: String,
        allVersions: Boolean,
    ): String =
        when {
            !info.canInstall -> "Browsing only: installing is off in Venus's config.yml (addons.install)"
            tab == AddonsTab.BROWSE -> browseCaption(info, search, source, allVersions)
            else -> installed.notice ?: installedCaption(installed, info.kind)
        }

    fun browseCaption(
        info: AddonInfoPacket,
        search: AddonSearchView,
        source: String,
        allVersions: Boolean,
    ): String {
        val what = "${info.loaders.firstOrNull()?.replaceFirstChar { it.uppercase() } ?: ""} ${noun(info.kind, plural = true)}"
        val where = if (allVersions) "any version" else info.gameVersion
        return when {
            search.loading && search.hits.isEmpty() -> "Searching ${sourceName(source)}..."
            search.error != null -> search.error
            else -> "$what for $where on ${sourceName(source)} - ${formatCount(search.total.toLong())} found"
        }
    }

    fun installedCaption(
        view: AddonInstalledView,
        kind: String?,
    ): String {
        val updates = view.entries.count { it.updateVersionId != null }
        return when {
            view.error != null -> view.error
            !view.loaded -> "Reading the ${noun(kind, plural = true)} folder..."
            updates > 0 -> "${view.entries.size} installed, $updates with updates"
            else -> "${view.entries.size} installed"
        }
    }

    // ---- Empty states ----

    /** What Browse says while it has no results. */
    fun browseEmptyText(
        search: AddonSearchView,
        query: String,
        source: String,
    ): String =
        when {
            search.loading -> "Searching..."
            search.error != null -> search.error
            query.isNotBlank() -> "Nothing on ${sourceName(source)} matches \"${query.trim()}\""
            else -> "Nothing found"
        }

    /** What Installed says while it has no rows. */
    fun installedEmptyText(
        view: AddonInstalledView,
        query: String,
        kind: String?,
    ): String =
        when {
            !view.loaded && view.error == null -> "Reading the ${noun(kind, plural = true)} folder..."
            view.error != null -> view.error
            query.isNotBlank() -> "No installed ${noun(kind, plural = true)} match \"${query.trim()}\""
            else -> "No ${noun(kind, plural = true)} installed yet"
        }

    /** What a project's version list says while it has no rows. */
    fun versionsEmptyText(
        view: AddonVersionsView,
        info: AddonInfoPacket?,
    ): String =
        when {
            view.loading -> "Loading versions..."
            view.error != null -> view.error
            view.allVersions -> "No ${info?.loaders?.firstOrNull() ?: ""} versions on ${sourceName(view.project.source)}"
            else -> "Nothing for ${info?.gameVersion ?: "this version"} yet; try All versions"
        }

    fun versionsTitle(
        view: AddonVersionsView,
        info: AddonInfoPacket?,
    ): String = if (view.allVersions) "All versions" else "Versions for ${info?.gameVersion ?: ""}"

    // ---- Rows ----

    /** The installed jars that match what was typed (name, file name or Modrinth title). */
    fun filterInstalled(
        entries: List<AddonInstalledEntryPacket>,
        query: String,
    ): List<AddonInstalledEntryPacket> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries
        return entries.filter { "${it.name} ${it.file} ${it.projectTitle.orEmpty()}".lowercase().contains(q) }
    }

    /** The second line of an installed row: the file, then where the jar was recognized. */
    fun installedSubtitle(
        entry: AddonInstalledEntryPacket,
        manySources: Boolean,
    ): String {
        val source =
            entry.projectTitle?.let { "${sourceName(entry.source ?: "modrinth")}: $it" }
                ?: if (manySources) "Not on Modrinth or Hangar" else "Not from Modrinth"
        return "${entry.file}  ·  $source"
    }

    /** The Update button's label, with a long version number cut to [maxVersion] characters. */
    fun updateLabel(
        version: String,
        maxVersion: Int = MAX_UPDATE_VERSION,
    ): String = "Update to ${if (version.length > maxVersion) version.take(maxVersion - 1) + "…" else version}"

    private const val MAX_UPDATE_VERSION = 10

    /** The byline of a project row: author and downloads. */
    fun projectByline(
        author: String,
        downloads: Long,
    ): String =
        buildString {
            if (author.isNotBlank()) append("by $author  ")
            append("${formatCount(downloads)} downloads")
        }

    /** The line under a project's title on its detail card. */
    fun detailByline(
        author: String,
        downloads: Long,
        follows: Long,
    ): String =
        listOfNotNull(
            author.takeIf { it.isNotBlank() }?.let { "by $it" },
            "${formatCount(downloads)} downloads",
            "${formatCount(follows)} followers",
        ).joinToString("  ·  ")

    /** What a version row says after its number and channel: date, game versions, dependencies and size. */
    fun versionDetails(version: AddonVersionPacket): String =
        buildList {
            add(version.published)
            if (version.gameVersions.isNotEmpty()) add(version.gameVersions.joinToString(", "))
            if (version.requiredDependencies > 0) add("needs ${version.requiredDependencies} more")
            add(formatBytes(version.sizeBytes))
        }.joinToString("  ·  ")

    /** The letter on a project's placeholder tile: its first letter or digit, or "?". */
    fun tileLetter(title: String): String = title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

    // ---- Search ----

    /** Whether typing has settled on a query that differs from the one the results answer. */
    fun shouldSearchAfterTyping(
        query: String,
        searchedQuery: String,
        changedAt: Long,
        now: Long,
    ): Boolean = query.trim() != searchedQuery.trim() && now - changedAt >= SEARCH_DEBOUNCE_MS

    // ---- Detail card ----

    /** Whether the card is tall enough for the gallery strip as well as the version list. */
    fun galleryFits(
        innerHeight: Int,
        lineHeight: Int,
    ): Boolean = innerHeight - DETAIL_HEAD_HEIGHT - MAX_DESCRIPTION_LINES * (lineHeight + 2) - 8 >= GALLERY_MIN_SPACE

    /** Whether [count] thumbnails overflow a strip [areaWidth] wide, so it needs arrows. */
    fun galleryHasArrows(
        count: Int,
        areaWidth: Int,
    ): Boolean = count > (areaWidth + GALLERY_GAP) / (GALLERY_W + GALLERY_GAP)

    /** How many thumbnails fit a strip [areaWidth] wide, at least one. */
    fun galleryVisible(
        areaWidth: Int,
        arrows: Boolean,
    ): Int {
        val arrowSpace = if (arrows) GALLERY_ARROW_W + 4 else 0
        return ((areaWidth - 2 * arrowSpace + GALLERY_GAP) / (GALLERY_W + GALLERY_GAP)).coerceAtLeast(1)
    }

    /** [offset] kept so the strip never scrolls past its last thumbnail. */
    fun clampGalleryOffset(
        offset: Int,
        count: Int,
        visible: Int,
    ): Int = offset.coerceIn(0, (count - visible).coerceAtLeast(0))

    /**
     * The width and height of the large gallery image, rounded down to a 16 px grid so resizing
     * the window does not bake a texture per frame.
     */
    fun lightboxSize(
        innerWidth: Int,
        innerHeight: Int,
        lineHeight: Int,
    ): Pair<Int, Int> =
        Pair(
            ((innerWidth - 2 * (GALLERY_ARROW_W + 16)) / 16 * 16).coerceAtLeast(16),
            ((innerHeight - 40 - lineHeight) / 16 * 16).coerceAtLeast(16),
        )

    /** The caption under the large image: its title and its place in the gallery. */
    fun lightboxCaption(
        image: AddonGalleryImagePacket,
        index: Int,
        count: Int,
    ): String = listOf(image.title, "${index + 1} / $count").filter { it.isNotBlank() }.joinToString("  ·  ")

    /** The image after ([step] 1) or before (-1) [index], wrapping round the gallery. */
    fun stepGallery(
        index: Int,
        step: Int,
        count: Int,
    ): Int = (index + step + count) % count

    private val LINE_BREAKS = Regex("\\s*[\\r\\n\\t\\u2028\\u2029]+\\s*")

    /** [text] with its line breaks as spaces: text drawn as one line has no glyph for them. */
    fun oneLine(text: String): String = text.replace(LINE_BREAKS, " ")

    /**
     * Splits [text] into lines no wider than [maxWidth] (as [width] measures), breaking at spaces,
     * and keeps the first [maxLines]. A single word wider than the line stays whole.
     */
    fun wrap(
        text: String,
        maxWidth: Int,
        maxLines: Int = MAX_DESCRIPTION_LINES,
        width: (String) -> Int,
    ): List<String> {
        if (text.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in oneLine(text).split(" ")) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (width(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines.add(current)
                current = word
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return (if (lines.isEmpty()) listOf(oneLine(text)) else lines).take(maxLines)
    }
}
