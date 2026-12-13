package dev.ilgax.venus.client.ui.compose.ui

/**
 * How the last server action behind a button ended. The button with the matching [key] shows a
 * brief ✓ or ✗ in place of its label for [FLASH_MS], then its label again; failures also get a toast
 * with the reason from the page itself.
 */
class ActionResult(
    val key: String,
    val ok: Boolean,
    val at: Long = System.currentTimeMillis(),
) {
    /** How far through its flash this result is, 0..1, or null once it is over. */
    fun flash(now: Long = System.currentTimeMillis()): Float? {
        val age = now - at
        return if (age in 0 until FLASH_MS) age / FLASH_MS.toFloat() else null
    }

    /** This result when it belongs to the button with [key], else null. */
    fun forKey(key: String): ActionResult? = takeIf { it.key == key }

    companion object {
        /** How long a button shows how its action ended. */
        const val FLASH_MS = 1400L
    }
}
