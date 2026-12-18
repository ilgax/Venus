package dev.ilgax.venus.client.ui.editor

import dev.ilgax.venus.client.ui.module.UiModuleRegistry
import dev.ilgax.venus.client.ui.profile.FactoryUiProfile
import dev.ilgax.venus.client.ui.profile.UiLayout
import dev.ilgax.venus.client.ui.profile.UiModuleSettings
import dev.ilgax.venus.client.ui.profile.UiProfile
import dev.ilgax.venus.client.ui.profile.UiShell
import dev.ilgax.venus.client.ui.profile.UiTheme

/** What "Reset to default" does to a profile, one function for each section of the editor. */
object SectionDefaults {
    /** Every colour back to the factory's; spacing and sizes stay. */
    fun colors(profile: UiProfile): UiProfile {
        val now = profile.theme
        return profile.copy(
            theme =
                UiTheme(
                    spacing = now.spacing,
                    cornerRadius = now.cornerRadius,
                    borderWidth = now.borderWidth,
                    contentPadding = now.contentPadding,
                    rowHeight = now.rowHeight,
                    controlHeight = now.controlHeight,
                    cardPadding = now.cardPadding,
                    navigationSize = now.navigationSize,
                    topBarHeight = now.topBarHeight,
                    animationScale = now.animationScale,
                ),
        )
    }

    /** The settings of the editor's Layout section: spacing, corners, menu, top bar and background. */
    fun layout(profile: UiProfile): UiProfile {
        val theme = UiTheme()
        val shell = UiShell()
        return profile.copy(
            theme = profile.theme.copy(spacing = theme.spacing, cornerRadius = theme.cornerRadius),
            shell =
                profile.shell.copy(
                    navigationPlacement = shell.navigationPlacement,
                    showTopBar = shell.showTopBar,
                    backgroundOpacity = shell.backgroundOpacity,
                ),
        )
    }

    /** A card's name and settings as they were when it was added; its place on the page stays. */
    fun card(
        profile: UiProfile,
        moduleId: String,
    ): UiProfile =
        profile.copy(
            modules =
                profile.modules.map { module ->
                    if (module.id != moduleId) return@map module
                    val factory = FactoryUiProfile.profile.modules.firstOrNull { it.id == moduleId && it.type == module.type }
                    module.copy(
                        title = factory?.title ?: UiModuleRegistry.builtIn.descriptor(module.type).displayName,
                        settings = factory?.settings ?: UiModuleSettings(),
                    )
                },
        )

    /** Whether Venus came with this page, so there is a default to go back to. */
    fun hasPage(pageId: String): Boolean = FactoryUiProfile.profile.pages.any { it.id == pageId }

    /**
     * A page Venus came with, back to its name, its cards and their places in both layouts. Cards added
     * to it go; its own cards return from wherever they were. Other pages keep theirs.
     */
    fun page(
        profile: UiProfile,
        pageId: String,
    ): UiProfile {
        val factory = FactoryUiProfile.profile
        val page = factory.pages.firstOrNull { it.id == pageId } ?: return profile

        fun cardsOn(source: UiProfile): Set<String> =
            (source.normalLayout.placements + source.compactLayout.placements)
                .filter { it.pageId == pageId }
                .mapTo(mutableSetOf()) { it.moduleId }

        val own = cardsOn(factory)
        val replaced = cardsOn(profile) + own

        fun restore(
            now: UiLayout,
            then: UiLayout,
        ) = UiLayout(now.placements.filterNot { it.moduleId in replaced } + then.placements.filter { it.pageId == pageId })

        // Already as it came: the same profile, not one with its cards in another order.
        fun state(source: UiProfile) =
            listOf(
                source.modules.filter { it.id in replaced }.toSet(),
                source.normalLayout.placements
                    .filter { it.moduleId in replaced }
                    .toSet(),
                source.compactLayout.placements
                    .filter { it.moduleId in replaced }
                    .toSet(),
            )

        val titled = profile.copy(pages = profile.pages.map { if (it.id == pageId) it.copy(title = page.title, icon = page.icon) else it })
        val restored =
            titled.copy(
                modules = profile.modules.filterNot { it.id in replaced } + factory.modules.filter { it.id in own },
                normalLayout = restore(profile.normalLayout, factory.normalLayout),
                compactLayout = restore(profile.compactLayout, factory.compactLayout),
            )
        return if (state(restored) == state(titled)) titled else restored
    }
}
