package dev.ilgax.venus.client.ui.render.font

import kotlinx.serialization.Serializable

private const val MONASPACE = "https://raw.githubusercontent.com/githubnext/monaspace/v1.400/fonts/Frozen%20Fonts"

/**
 * A typeface Venus can draw with: shipped in the jar, or downloaded on demand from a pinned URL
 * into `config/venus/fonts` and kept only when its SHA-256 matches. Every file is a static
 * TrueType font, the only kind Minecraft's FreeType renderer loads.
 */
interface FontFile {
    val label: String

    /** File name in the jar (bundled) or in the font cache (downloaded); empty for Minecraft's font. */
    val fileName: String

    /** SHA-256 of the downloaded file; null for faces that are bundled or not a file at all. */
    val sha256: String?

    /** Where a downloadable file comes from, pinned to a release or commit. */
    val url: String

    /** Size in GUI units, chosen so capitals stand about as tall as Minecraft's. */
    val size: Float

    /** Fetched from [url] when picked. */
    val downloadable: Boolean get() = sha256 != null

    /** Shipped inside the jar. */
    val bundled: Boolean get() = fileName.isNotEmpty() && sha256 == null

    /** Path of the bundled file inside the jar. */
    val resource: String get() = "/assets/venus/font/$fileName"
}

/** The interface typeface. Mona Sans ships in the jar; the others download when picked. */
@Serializable
enum class UiFace(
    override val label: String,
    override val fileName: String,
    override val sha256: String?,
    override val url: String,
    override val size: Float,
) : FontFile {
    MONA_SANS("Mona Sans", "mona_sans_medium.ttf", null, "", 9.5f),
    HUBOT_SANS(
        "Hubot Sans",
        "hubot_sans_medium.ttf",
        "d7bcdb2ddbd932c6d76b1354c580409e97717ffec5c85dcc5ee9bfccdcef9579",
        "https://raw.githubusercontent.com/github/hubot-sans/d4b2f67cd7686f5907296d3f027112bbc4f69f42/fonts/ttf/HubotSans-Medium.ttf",
        9.5f,
    ),
    IBM_PLEX_SANS(
        "IBM Plex Sans",
        "ibm_plex_sans_medium.ttf",
        "331c8639d7598b2cde62a911a71db195e30cb655cd6bdf2e324a7e984955f907",
        "https://raw.githubusercontent.com/IBM/plex/39276912b05f700ee1dd491950c35d8697214208/packages/plex-sans/fonts/complete/ttf/IBMPlexSans-Medium.ttf",
        9.9f,
    ),
    FIGTREE(
        "Figtree",
        "figtree_medium.ttf",
        "358a4de79ae6c3fd7c6a54fcd778c1101ba376af75b8463e715df6988387bc19",
        "https://raw.githubusercontent.com/erikdkennedy/figtree/032dfa7fe219ef3a02890d6d3add84eacc9aebfe/fonts/ttf/Figtree-Medium.ttf",
        9.9f,
    ),
    ATKINSON_HYPERLEGIBLE(
        "Atkinson Hyperlegible",
        "atkinson_hyperlegible_regular.ttf",
        "7fb917c89019896d0b52ee84b7cbb3304c18cb90b19a62f5e32712bd23e97669",
        "https://raw.githubusercontent.com/googlefonts/atkinson-hyperlegible/1cb311624b2ddf88e9e37873999d165a8cd28b46/fonts/ttf/AtkinsonHyperlegible-Regular.ttf",
        10.4f,
    ),
}

/**
 * The console's typeface. The five Monaspace families share one grid, so any of them fits the
 * console layout. Neon ships in the jar; the others download from the Monaspace release when
 * picked. Each is the "Frozen" TrueType build, which keeps the contextual alternates texture
 * healing relies on.
 */
@Serializable
enum class ConsoleFace(
    override val label: String,
    override val fileName: String,
    override val sha256: String?,
) : FontFile {
    NEON("Neon", "monaspace_neon_frozen_regular.ttf", null),
    ARGON("Argon", "monaspace_argon_frozen_regular.ttf", "2ed7e9de4b535f8b97bce433892e4cc0fc69636b075369d6931339a8b79f34f0"),
    XENON("Xenon", "monaspace_xenon_frozen_regular.ttf", "21cc74e88ec6fd3a37cc2ad167ca8d6f7e7c81936694b5c0296fd850505299ab"),
    RADON("Radon", "monaspace_radon_frozen_regular.ttf", "165c4f5b361643abb6a968a414e49e301cba54eb9dbba0ed1622bbab9f39448b"),
    KRYPTON("Krypton", "monaspace_krypton_frozen_regular.ttf", "6a25353a9584464293d372077a8d2914e33df5e0adb90395c034fd12143f6dc5"),

    /** Minecraft's own font, without texture healing. */
    MINECRAFT("Minecraft", "", null),
    ;

    override val url: String
        get() = "$MONASPACE/Monaspace%20$label/Monaspace${label}Frozen-Regular.ttf"

    override val size: Float get() = 9f
}
