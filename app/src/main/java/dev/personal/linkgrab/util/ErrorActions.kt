package dev.personal.linkgrab.util

import dev.personal.linkgrab.data.FormatSelector

/** A one-tap fix offered next to a failed download. Stored by name on the download item. */
enum class ErrorAction(val label: String) {
    INSTAGRAM_LOGIN("FIX INSTAGRAM LOGIN"),
    UPDATE_ENGINE("UPDATE YT-DLP AND RETRY"),
    USE_MOBILE_DATA("USE MOBILE DATA"),
    DOWNLOAD_AGAIN("DOWNLOAD AGAIN");

    companion object {
        fun fromName(name: String?): ErrorAction? = entries.firstOrNull { it.name == name }
    }
}

object ErrorActions {
    const val WIFI_ONLY_MESSAGE = "Wi-Fi only is on, and you're on mobile data."

    private val NETWORK = listOf(
        "Network is unreachable", "Unable to resolve", "No address associated",
        "timed out", "timeout", "Connection reset", "Connection refused"
    )
    private val INSTAGRAM_AUTH = listOf(
        "login", "rate-limit", "empty media response", "cookie", "authrequired",
        "not accessible", "Requested content is not available", "401", "403", "private"
    )
    private val BROKEN_EXTRACTOR = listOf(
        "Unable to extract", "Unsupported URL", "yt-dlp", "Sign in to confirm",
        "HTTP Error 400", "Requested format is not available", "nsig", "player response"
    )

    /** Picks the fix most likely to help, or null when there is nothing the app can do about it. */
    fun forThrowable(error: Throwable, url: String, hasInstagramCookies: Boolean): ErrorAction? {
        val message = error.message.orEmpty()
        fun has(words: List<String>) = words.any { message.contains(it, ignoreCase = true) }
        if (has(NETWORK)) return null
        if (FormatSelector.isInstagramUrl(url) && (!hasInstagramCookies || has(INSTAGRAM_AUTH))) {
            return ErrorAction.INSTAGRAM_LOGIN
        }
        if (has(BROKEN_EXTRACTOR)) return ErrorAction.UPDATE_ENGINE
        return null
    }
}
