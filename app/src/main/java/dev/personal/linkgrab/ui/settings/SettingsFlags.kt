package dev.personal.linkgrab.ui.settings

/** One-shot hints passed to the Settings screen when another screen sends the user there. */
object SettingsFlags {
    @Volatile var openInstagram: Boolean = false

    /** Returns true once, then resets, so the Instagram card only auto-expands for the screen that asked. */
    fun consumeOpenInstagram(): Boolean {
        val value = openInstagram
        openInstagram = false
        return value
    }
}
