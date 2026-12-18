package dev.ilgax.venus.client.ui.shell

/**
 * The words of a confirm dialog, taken from its question. Pages ask "Verb object?" ("Delete
 * world.zip?", "Ban Steve?"), so the confirm button can repeat the action and its object instead
 * of a bare Confirm, and an irreversible action can ask the reader to type the object's name.
 */
object ConfirmText {
    /**
     * The confirm button's label: the question's own words without the question mark ("Delete
     * world.zip"), just its verb when that would not [fit], and Confirm for a title that is no question.
     */
    fun label(
        title: String,
        fits: (String) -> Boolean,
    ): String {
        val trimmed = title.trim()
        if (!trimmed.endsWith("?")) return DEFAULT
        val phrase = trimmed.dropLast(1).trim().removeSuffix(" now")
        if (phrase.isEmpty()) return DEFAULT
        return if (fits(phrase)) phrase else phrase.substringBefore(' ')
    }

    /** What the reader types to confirm an irreversible "Verb object?": the object. Null when there is none. */
    fun required(title: String): String? =
        title
            .trim()
            .removeSuffix("?")
            .trim()
            .substringAfter(' ', "")
            .trim()
            .ifEmpty { null }

    /** Whether [typed] names [required], ignoring case and the spaces around it. */
    fun matches(
        typed: String,
        required: String,
    ): Boolean = typed.trim().equals(required.trim(), ignoreCase = true)

    const val DEFAULT = "Confirm"
}
