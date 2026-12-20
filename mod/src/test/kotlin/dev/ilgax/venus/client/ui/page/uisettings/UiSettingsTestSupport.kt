package dev.ilgax.venus.client.ui.page.uisettings

import dev.ilgax.venus.client.ui.component.SegmentMath
import dev.ilgax.venus.client.ui.compose.FakeMeasurer
import dev.ilgax.venus.client.ui.compose.RecordingCanvas
import dev.ilgax.venus.client.ui.compose.node.CanvasNode
import dev.ilgax.venus.client.ui.compose.node.TextNode
import dev.ilgax.venus.client.ui.compose.node.VNode
import dev.ilgax.venus.client.ui.compose.runtime.ComposeHost
import dev.ilgax.venus.client.ui.compose.runtime.NodeRenderer
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.EffectsConfig
import dev.ilgax.venus.client.ui.core.EffectsLevel
import dev.ilgax.venus.client.ui.page.SettingsParts
import dev.ilgax.venus.client.ui.render.font.ConsoleFace
import dev.ilgax.venus.client.ui.render.font.FontFile
import dev.ilgax.venus.client.ui.render.font.UiFace

/** UI settings the test sets directly; setters change them like the real ones and are counted. */
class FakeUiSettingsSession : UiSettingsSession {
    override val paletteLabels: List<String> = listOf("Dusk", "Dawn")
    override var palette = 0
    override var fonts = true
    override var textSize = 1
    override var reduceEffects = false

    override fun pickTextSize(index: Int) {
        textSize = index
    }

    override fun useReducedEffects(on: Boolean) {
        reduceEffects = on
    }

    override var guiScale = 0
    override val guiScaleChoices: List<Int> = listOf(1, 2, 3, 4)
    override var config = EffectsConfig()
    override var gpu = GpuSupport(shapes = true, graphs = true)
    override var uiFont = UiFace.MONA_SANS
    override var consoleFont = ConsoleFace.NEON
    override var warnings: List<String> = emptyList()
    override var motionReduced = false
    override var motionScale = 1f
    val statuses = mutableMapOf<FontFile, FaceStatus>()
    val downloads = mutableListOf<FontFile>()
    var scaleReapplied = 0

    override fun faceStatus(face: FontFile): FaceStatus = statuses[face] ?: FaceStatus.Ready

    override fun pickPalette(index: Int) {
        palette = index
    }

    override fun useFonts(on: Boolean) {
        fonts = on
    }

    override fun previewScale(choice: Int) =
        ScalePreview(
            maxOf(choice, 1),
            maxOf(choice, 1) / 2f,
            1920 / maxOf(choice, 1),
            1080 / maxOf(choice, 1),
        )

    override fun applyGuiScale(scale: Int) {
        guiScale = scale
        scaleReapplied++
    }

    override fun applyConfig(config: EffectsConfig) {
        this.config = config
    }

    override fun applyPreset(level: EffectsLevel) {
        config = EffectsConfig.of(level)
    }

    override fun pickUiFace(face: UiFace) {
        uiFont = face
        fonts = true
        downloads += face
    }

    override fun pickConsoleFace(face: ConsoleFace) {
        consoleFont = face
        downloads += face
    }
}

/** Records the logo and the text the page drew. */
class SettingsRecorder : RecordingCanvas() {
    val logos = mutableListOf<Triple<Int, Int, Int>>()
    val icons = mutableListOf<String>()

    override fun logo(
        cx: Int,
        cy: Int,
        radius: Int,
    ) {
        logos += Triple(cx, cy, radius)
    }

    override fun icon(
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) {
        icons += name
    }
}

/**
 * The real Settings overview content on a [ComposeHost] with a fixed-width font, driven by a fake
 * session. Clicks go through the host's input dispatcher like the game's would.
 */
class UiSettingsHarness(
    val parts: SettingsParts = SettingsParts.FULL,
    val width: Int = 560,
    val height: Int = 340,
    profile: String = "My Profile",
) {
    val session = FakeUiSettingsSession()
    var customized = 0
    var themeChanges = 0
    var screenFonts = 0

    val state =
        UiSettingsState(
            session = session,
            profileNameProvider = { profile },
            customize = { customized++ },
            parts = parts,
            themeChanged = { themeChanges++ },
            openScreenFonts = { screenFonts++ },
        )
    val host = ComposeHost(FakeMeasurer)
    private var nanos = 0L

    init {
        host.setContent { UiSettingsContent(state, width, height) }
        host.setBounds(Bounds(0, 0, width, height))
        frame()
    }

    /** One render frame: poll the session, recompose, lay out. */
    fun frame() {
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
        state.poll()
        nanos += 16_000_000
        host.frame(nanos)
    }

    fun all(): Sequence<VNode> {
        val out = ArrayList<VNode>()

        fun walk(node: VNode) {
            out += node
            node.children.forEach(::walk)
        }
        walk(host.root)
        return out.asSequence()
    }

    fun textNodes(): List<TextNode> = all().filterIsInstance<TextNode>().toList()

    fun texts(): List<String> = textNodes().map { it.text }

    fun hasText(text: String): Boolean = texts().any { it == text }

    fun textNode(text: String): TextNode = textNodes().first { it.text == text }

    /** Whether a chip or eyebrow label with this text is on the page. */
    fun hasLabel(text: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.layoutKey == text }

    fun label(text: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.layoutKey == text }

    private fun CanvasNode.isButton(label: String): Boolean {
        val key = layoutKey as? Pair<*, *> ?: return false
        return key.first == label && key.second !is Boolean
    }

    fun hasButton(label: String): Boolean = all().filterIsInstance<CanvasNode>().any { it.isButton(label) }

    fun button(label: String): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.isButton(label) }

    /** Every segmented control, top to bottom. */
    fun controls(): List<CanvasNode> =
        all()
            .filterIsInstance<CanvasNode>()
            .filter { (it.layoutKey as? List<*>)?.all { label -> label is String } == true && it.layoutKey != emptyList<String>() }
            .sortedBy { it.bounds.y }
            .toList()

    /** The segmented control whose labels are [labels]. */
    fun control(labels: List<String>): CanvasNode = controls().first { it.layoutKey == labels }

    fun hasControl(labels: List<String>): Boolean = controls().any { it.layoutKey == labels }

    /** Clicks segment [index] of the control with [labels]. */
    fun pick(
        labels: List<String>,
        index: Int,
    ) {
        val control = control(labels)
        // The control learns where its segments are when it draws.
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }
        val segment = SegmentMath.bounds(control.bounds, labels.map(FakeMeasurer::width))[index]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        host.input.mouseReleased(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    /** Clicks segment [index] of the [nth] control (top to bottom) with [labels], for controls that share their labels. */
    fun pickNth(
        labels: List<String>,
        nth: Int,
        index: Int,
    ) {
        val control = controls().filter { it.layoutKey == labels }[nth]
        RecordingCanvas().also { NodeRenderer.draw(host.root, it) }
        val segment = SegmentMath.bounds(control.bounds, labels.map(FakeMeasurer::width))[index]
        host.input.mouseClicked(segment.centerX.toDouble(), segment.centerY.toDouble(), 0)
        frame()
    }

    fun click(node: VNode): Boolean {
        val handled = host.input.mouseClicked(node.bounds.centerX.toDouble(), node.bounds.centerY.toDouble(), 0)
        frame()
        return handled
    }

    fun click(label: String): Boolean = click(button(label))

    fun clickLabel(label: String): Boolean = click(label(label))

    fun gear(): CanvasNode = all().filterIsInstance<CanvasNode>().first { it.layoutKey == GEAR_KEY }

    fun hasGear(): Boolean = all().filterIsInstance<CanvasNode>().any { it.layoutKey == GEAR_KEY }

    fun openFonts() = click(gear())

    fun key(code: Int): Boolean {
        val handled = host.input.keyPressed(code, 0)
        frame()
        return handled
    }

    /** Scrolls the wheel down by [notches] with the pointer at ([x], [y]). */
    fun scroll(
        notches: Int,
        x: Int = 10,
        y: Int = 10,
    ): Boolean {
        val handled = host.input.mouseScrolled(x, y, -notches.toDouble())
        frame()
        return handled
    }

    fun draw(): SettingsRecorder = SettingsRecorder().also { NodeRenderer.draw(host.root, it) }

    fun dispose() = host.dispose()
}
