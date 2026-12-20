package dev.ilgax.venus.client.ui.core

/**
 * How serious a confirm is. Pages title a confirm "Verb object?" ("Delete world.zip?"): the dialog
 * repeats those words on its confirm button, and for [IRREVERSIBLE] the reader types the object's
 * name before the button works.
 */
enum class ModalKind {
    INFO,
    WARN,
    DANGER,
    CONFIRM,

    /** Can't be undone, such as deleting a file: the reader types the object's name to confirm. */
    IRREVERSIBLE,
}

data class VenusModalRequest(
    val kind: ModalKind,
    val title: String,
    val message: String,
    val confirmLabel: String = "Confirm",
    val cancelLabel: String = "Cancel",
    val onConfirm: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val dismissOnOutsideClick: Boolean = true,
    val dismissOnEscape: Boolean = true,
    /** Text the reader must type before confirm works; null for a plain dialog. */
    val requiredText: String? = null,
    /** Labelled key fingerprints to compare, drawn in colour-coded groups. */
    val fingerprints: List<Pair<String, String>> = emptyList(),
)

enum class ToastKind {
    INFO,
    SUCCESS,
    WARN,
    DANGER,
    ;

    /** The toast's accent: its edge bar and border. */
    val color: Int
        get() =
            when (this) {
                INFO -> VenusTheme.INFO
                SUCCESS -> VenusTheme.SUCCESS
                WARN -> VenusTheme.WARNING
                DANGER -> VenusTheme.DANGER
            }
}
