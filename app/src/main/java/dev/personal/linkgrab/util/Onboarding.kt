package dev.personal.linkgrab.util

import android.content.Context

/** Remembers that the welcome screen has been shown, so it only appears once. */
object Onboarding {
    private const val PREFS = "onboarding"
    private const val KEY = "welcome_done"

    fun isDone(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun markDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
    }
}
