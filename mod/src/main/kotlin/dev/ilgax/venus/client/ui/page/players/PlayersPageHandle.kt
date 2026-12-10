package dev.ilgax.venus.client.ui.page.players

/**
 * What the screen needs from whichever Players page is in use (the classic one or the Compose
 * one): jumping to a player's profile, closing a dialog on Escape, and telling which profile is open.
 */
interface PlayersPageHandle {
    /** Opens [uuid]'s profile and asks the server for its details. */
    fun selectAndNavigate(uuid: String)

    /** Closes the page's own dialog if one is open; false when there was none (Escape then closes the panel). */
    fun dismissModal(): Boolean

    /** The UUID of the profile that is open, or null on the list. */
    fun selectedPlayerUuid(): String?
}
