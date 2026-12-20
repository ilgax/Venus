package dev.ilgax.venus.client.ui.core

import dev.ilgax.venus.client.ui.profile.UiTheme
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every colour Venus draws comes from the theme, so Dusk, Dawn and custom profiles recolour all of it.
 * A raw ARGB literal is only allowed in the theme itself, the palettes and the profile defaults;
 * elsewhere only alpha and RGB masks (`and 0x00FFFFFF`, `or 0xFF000000`) may appear.
 */
class ThemeColorsTest {
    private val root = File("src/main/kotlin")
    private val allowed = setOf("VenusTheme.kt", "VenusPalette.kt", "UiProfileModels.kt")
    private val literal = Regex("0x[0-9A-Fa-f]{8}")
    private val mask = Regex("""\b(and|or)\s+\(?0x(00FFFFFF|FF000000)""")

    @Test
    fun `no raw colours outside the theme`() {
        assertTrue(root.isDirectory, "run from the mod project")
        val found =
            root
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" && it.name !in allowed }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { index, line ->
                        val code = line.substringBefore("//")
                        val cleaned = mask.replace(code, "")
                        if (literal.containsMatchIn(cleaned)) "${file.relativeTo(root)}:${index + 1}: ${line.trim()}" else null
                    }
                }.toList()
        assertEquals(emptyList(), found, "Use a VenusTheme token instead of a raw colour")
    }

    @Test
    fun `greyed-out text and field outlines need 3 to 1`() {
        val faint = UiTheme(textMuted = UiTheme().surface)
        val warnings = UiThemeRuntime.contrastWarnings(faint)
        assertTrue(warnings.any { it.startsWith("Greyed-out text on cards") }, warnings.toString())
        assertTrue(warnings.any { it.startsWith("Field outlines on cards") }, warnings.toString())
        assertTrue(warnings.any { it.contains("needs 3.0:1") }, warnings.toString())
    }

    @Test
    fun `accent buttons label with the window colour`() {
        UiThemeRuntime.activate(VenusPalette.DUSK.resolve(UiTheme()))
        assertEquals(VenusTheme.WINDOW, VenusTheme.ON_ACCENT)
        UiThemeRuntime.activate(VenusPalette.DAWN.resolve(UiTheme()))
        assertEquals(VenusTheme.WINDOW, VenusTheme.ON_ACCENT)
        UiThemeRuntime.reset()
    }
}
