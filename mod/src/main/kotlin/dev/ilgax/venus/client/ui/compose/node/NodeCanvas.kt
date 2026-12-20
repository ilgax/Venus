package dev.ilgax.venus.client.ui.compose.node

import dev.ilgax.venus.client.ui.component.ConsoleLineParser
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind

/**
 * Look of a [NodeCanvas.button], matching the classic `VenusControls.Style`. [Primary] is for the one
 * main action of a page; [Outline] is for an action repeated on every row of a list.
 */
enum class ButtonStyle { Primary, Secondary, Ghost, Outline, Danger }

/** How a remote image fills its box: [Cover] crops to fill it, [Contain] shows the whole image centered. */
enum class ImageFit { Cover, Contain }

/** Measures text for the layout engine; the only font knowledge layout needs. */
interface TextMeasurer {
    /** Width in GUI pixels of [text] drawn on a single line. */
    fun width(text: String): Int

    /** Height in GUI pixels of one line of text. */
    val lineHeight: Int
}

/**
 * What nodes draw with. Keeps the node tree, layout and tests free of Minecraft: the real
 * implementation ([VenusNodeCanvas]) maps these calls onto `VenusDraw`, tests record them.
 * All coordinates are absolute GUI pixels.
 */
interface NodeCanvas : TextMeasurer {
    /**
     * A rounded box: fill (a vertical gradient from [fill] to [fillEnd]), then a
     * [borderWidth] border over it. A zero-alpha colour paints nothing.
     */
    fun box(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fill: Int,
        fillEnd: Int = fill,
        border: Int = 0,
        borderWidth: Int = 1,
        glass: Float = 0f,
    )

    /** One line of text at [x] and [y] (top-left), cut with an ellipsis when wider than [maxWidth]. */
    fun text(
        text: String,
        x: Int,
        y: Int,
        color: Int,
        maxWidth: Int,
    )

    /** Restricts drawing to a rectangle until the matching [popClip]; clips nest. */
    fun pushClip(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    )

    fun popClip()

    // The shapes below map onto the shared Venus drawing helpers, so composables look like the
    // classic pages. They default to drawing nothing, which keeps test canvases small.

    /** A soft drop shadow or glow behind a rectangle. */
    fun shadow(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        spread: Int,
        strength: Float,
        color: Int,
        radius: Int,
        offsetY: Int,
    ) {}

    /** A rounded card with a faint lit top edge, for primary containers. */
    fun glassCard(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        fill: Int,
        border: Int,
        radius: Int,
    ) {}

    /** A one pixel line that fades out at both ends. */
    fun separator(
        x: Int,
        y: Int,
        width: Int,
    ) {}

    /** A thin horizontal progress bar; [progress] runs from 0 to 1. */
    fun progress(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        color: Int,
    ) {}

    /** A pill tag with a tinted fill; it is `width(label) + 12` wide. */
    fun chip(
        label: String,
        x: Int,
        y: Int,
        color: Int,
    ) {}

    /** Small spaced-out uppercase label (see [eyebrowWidth] for its width). */
    fun eyebrow(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {}

    /** Text drawn larger by [scale], with its top left at [x] and [y]. */
    fun scaledText(
        text: String,
        x: Int,
        y: Int,
        scale: Float,
        color: Int,
    ) {}

    /** A Venus button: [hover] (0..1) is how far the hover fade has got. */
    fun button(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        label: String,
        hover: Float,
        style: ButtonStyle,
        enabled: Boolean,
        icon: String?,
    ) {}

    /**
     * A button whose request is waiting for the server: no label, a spinner in its middle. A canvas
     * that doesn't draw one sees it as a disabled "..." button.
     */
    fun busyButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        style: ButtonStyle,
    ) = button(x, y, width, height, "...", 0f, style, false, null)

    /**
     * A button showing how its action ended: a ✓ when [ok], else a ✗, [progress] (0..1) through the
     * brief flash. A canvas that doesn't draw one sees the plain button.
     */
    fun resultButton(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        label: String,
        ok: Boolean,
        progress: Float,
        style: ButtonStyle,
    ) = button(x, y, width, height, label, 0f, style, true, null)

    /**
     * An on/off switch: a track with a knob that is [progress] (0 off, 1 on) of the way across, [hover]
     * (0..1) into its hover fade. The default is a plain box, so a canvas that doesn't animate still sees it.
     */
    fun switch(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        progress: Float,
        hover: Float,
        enabled: Boolean,
    ) = box(x, y, width, height, height / 2, 0)

    /** A player avatar: the generated colour tile, or a plain square when [showHeads] is off. */
    fun playerHead(
        x: Int,
        y: Int,
        size: Int,
        uuid: String,
        showHeads: Boolean,
    ) {}

    /** A line of the player list: head, name, operator chip and online status. */
    fun playerRow(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        name: String,
        uuid: String,
        online: Boolean,
        operator: Boolean,
        hovered: Boolean,
        showHeads: Boolean,
        selected: Boolean = false,
    ) {}

    /** Centered icon, message and optional subtext for an area with nothing to list. */
    fun emptyState(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        icon: String,
        message: String,
        subtext: String?,
    ) {}

    /** The Venus mark in the theme's gold and rose, centred on [cx] and [cy]; [radius] sizes it as the classic pages did. */
    fun logo(
        cx: Int,
        cy: Int,
        radius: Int,
    ) {}

    /** A small Venus glyph, [ICON_SIZE] pixels square. */
    fun icon(
        name: String,
        x: Int,
        y: Int,
        color: Int,
    ) {}

    /**
     * One log line of the console, in the console font: dim timestamp, `[logger/LEVEL]` tag and the
     * message coloured by level, with a stripe and wash behind warnings and errors. [selected]
     * tints it as chosen; [hovered] (when not selected) as under the pointer.
     */
    fun consoleLine(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        line: ConsoleLineParser.Parsed,
        selected: Boolean,
        hovered: Boolean,
    ) {}

    /** Pixels one character advances in the monospace code font (see [codeText]). */
    val codeAdvance: Float get() = width("0").toFloat()

    /** Height of one line of the code font. */
    val codeLineHeight: Int get() = lineHeight

    /**
     * One run of [text] in the monospace code font (the console's), top-left at [x] and [y], not cut
     * or shaped: character `n` sits `n * codeAdvance` pixels from [x], which the code editor relies on.
     */
    fun codeText(
        text: String,
        x: Int,
        y: Int,
        color: Int,
    ) {}

    /** A small status dot with a halo that pulses while [live]; [x] and [y] are its centre. */
    fun pulseDot(
        x: Int,
        y: Int,
        color: Int,
        live: Boolean,
    ) {}

    /**
     * An image fetched from a URL (an addon's icon or gallery picture), drawn into the box. It
     * loads in the background and returns false until it is ready, so the caller can draw a
     * placeholder meanwhile; true once it was drawn. The default draws nothing and returns false.
     */
    fun remoteImage(
        url: String?,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radius: Int,
        fit: ImageFit,
    ): Boolean = false

    /** A tooltip box listing [lines] with its top left at [x] and [y], on top of whatever is there. */
    fun tooltip(
        lines: List<String>,
        x: Int,
        y: Int,
    ) {}

    /** A scrollbar for a scroll container of [contentHeight] pixels scrolled down by [scroll]. */
    fun scrollbar(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        scroll: Int,
        contentHeight: Int,
    ) {}

    /** A small loading spinner of [SPINNER_SIZE] pixels, centred on [cx] and [cy]. A canvas that doesn't animate draws nothing. */
    fun spinner(
        cx: Int,
        cy: Int,
        color: Int,
    ) {}

    /** A dialog of [kind] at rest, as the panel shows it; the gallery draws one of each. */
    fun dialog(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        kind: ModalKind,
        title: String,
        message: String,
        confirm: String,
        cancel: String,
    ) {}

    /** A toast of [kind] at rest, as the panel's corner shows it. */
    fun toast(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        kind: ToastKind,
        title: String?,
        message: String,
    ) {}

    companion object {
        /** How wide and tall [spinner] draws. */
        const val SPINNER_SIZE = 10

        /** Side of a Venus icon in GUI pixels. */
        const val ICON_SIZE = 9
    }
}

/** Width of [text] drawn as an eyebrow label: uppercase, one pixel between letters. */
fun TextMeasurer.eyebrowWidth(text: String): Int = text.uppercase().sumOf { width(it.toString()) + 1 }
