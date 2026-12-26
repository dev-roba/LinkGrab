package dev.personal.linkgrab.data.history

/** Search and filter rules for the library. Pure, so it is unit-tested. */
object LibraryFilter {
    /**
     * [query] words must ALL appear somewhere in the title, link or type (so "insta photo" works).
     * [type] is "ALL" or a download type name; [favoritesOnly] keeps starred items.
     */
    fun apply(items: List<HistoryEntity>, query: String, type: String, favoritesOnly: Boolean): List<HistoryEntity> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return items.filter { item ->
            (type == "ALL" || item.downloadType == type) &&
                (!favoritesOnly || item.favorite) &&
                words.all { word -> "${item.title} ${item.url} ${item.downloadType}".lowercase().contains(word) }
        }
    }
}
