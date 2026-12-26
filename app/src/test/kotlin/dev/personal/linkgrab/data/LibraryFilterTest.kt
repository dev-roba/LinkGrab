package dev.personal.linkgrab.data

import dev.personal.linkgrab.data.history.HistoryEntity
import dev.personal.linkgrab.data.history.LibraryFilter
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryFilterTest {
    private fun item(id: Long, title: String, url: String, type: String, favorite: Boolean = false) =
        HistoryEntity(id = id, url = url, title = title, mimeType = "x/y", mediaUri = "content://m/$id", downloadType = type, favorite = favorite)

    private val items = listOf(
        item(1, "Weekend trip", "https://www.instagram.com/p/AAA/", "IMAGE", favorite = true),
        item(2, "Lo-fi beats", "https://www.youtube.com/watch?v=BBB", "AUDIO"),
        item(3, "Match highlights", "https://www.youtube.com/watch?v=CCC", "VIDEO", favorite = true),
        item(4, "Funny cat", "https://www.tiktok.com/@u/video/1", "VIDEO")
    )

    private fun ids(result: List<HistoryEntity>) = result.map { it.id }

    @Test fun blankQueryAndAllReturnsEverythingInOrder() {
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(LibraryFilter.apply(items, "   ", "ALL", false)))
    }

    @Test fun searchMatchesTitleHostAndTypeCaseInsensitively() {
        assertEquals(listOf(1L), ids(LibraryFilter.apply(items, "WEEKEND", "ALL", false)))
        assertEquals(listOf(2L, 3L), ids(LibraryFilter.apply(items, "youtube", "ALL", false)))
        assertEquals(listOf(1L), ids(LibraryFilter.apply(items, "image", "ALL", false)))
    }

    @Test fun everyWordMustMatch() {
        assertEquals(listOf(3L), ids(LibraryFilter.apply(items, "youtube match", "ALL", false)))
        assertEquals(emptyList(), ids(LibraryFilter.apply(items, "youtube cat", "ALL", false)))
    }

    @Test fun typeAndFavoritesCombineWithSearch() {
        assertEquals(listOf(3L, 4L), ids(LibraryFilter.apply(items, "", "VIDEO", false)))
        assertEquals(listOf(3L), ids(LibraryFilter.apply(items, "", "VIDEO", true)))
        assertEquals(listOf(1L, 3L), ids(LibraryFilter.apply(items, "", "ALL", true)))
        assertEquals(emptyList(), ids(LibraryFilter.apply(items, "lo-fi", "ALL", true)))
    }
}
