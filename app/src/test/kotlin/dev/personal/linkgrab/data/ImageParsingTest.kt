package dev.personal.linkgrab.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageParsingTest {
    private fun thumbs(vararg sizes: Pair<String, Int>) =
        sizes.joinToString(",", "[", "]") { (name, width) -> """{"url":"https://cdn.example.com/$name","width":$width,"height":${width * 5 / 4}}""" }

    @Test fun carouselOfTwoPhotosAndAVideoKeepsOrderAndBestResolution() {
        val output = """
            WARNING: something harmless
            {"id":"a","title":"Post by someone","uploader":"someone","thumbnails":${thumbs("a_360.jpg" to 360, "a_720.jpg" to 720, "a_1440.jpg" to 1440)},"formats":[]}

            {"id":"b","thumbnails":${thumbs("b_540.jpg" to 540, "b_1080.jpg" to 1080)}}
            {"id":"c","thumbnails":${thumbs("c_720.jpg" to 720)},"formats":[{"url":"https://cdn.example.com/c.mp4"}]}
        """.trimIndent()
        val result = ImageParsing.parseYtDlpOutput(output)
        assertEquals(3, result.items.size)
        assertEquals(listOf(0, 1, 2), result.items.map { it.index })
        assertEquals("https://cdn.example.com/a_1440.jpg", result.items[0].url)
        assertEquals("https://cdn.example.com/a_360.jpg", result.items[0].thumbUrl)
        assertEquals("https://cdn.example.com/b_1080.jpg", result.items[1].url)
        assertEquals(listOf(false, false, true), result.items.map { it.isVideo })
        assertEquals(2, result.photos.size)
        assertEquals("Post by someone", result.title)
        assertEquals("someone", result.uploader)
    }

    @Test fun thumbnailsWithoutSizesUseTheLastOne() {
        val output = """{"thumbnails":[{"url":"https://cdn.example.com/small.jpg"},{"url":"https://cdn.example.com/large.jpg"}]}"""
        val item = ImageParsing.parseYtDlpOutput(output).items.single()
        assertEquals("https://cdn.example.com/large.jpg", item.url)
    }

    @Test fun insecureOrMissingThumbnailsAreSkipped() {
        val output = """
            {"thumbnails":[{"url":"http://cdn.example.com/insecure.jpg","width":900,"height":900}]}
            {"title":"no thumbs"}
        """.trimIndent()
        assertTrue(ImageParsing.parseYtDlpOutput(output).items.isEmpty())
    }

    @Test fun garbageOutputGivesNoItems() {
        assertTrue(ImageParsing.parseYtDlpOutput("ERROR: nope\n{ not json").items.isEmpty())
        assertTrue(ImageParsing.parseGalleryDl("").items.isEmpty())
        assertTrue(ImageParsing.parseGalleryDl("[oops").items.isEmpty())
    }

    @Test fun galleryDlRowsBecomePhotosAndVideos() {
        val output = """
            [[2,{"category":"twitter"}],
             [3,"https://pbs.twimg.com/media/A.jpg?name=orig",{"extension":"jpg","width":2048,"height":1365,"username":"bob","content":"Hello world\nsecond line"}],
             [3,"https://video.twimg.com/v.mp4",{"extension":"mp4"}],
             [3,"http://insecure.example.com/x.jpg",{"extension":"jpg"}],
             [6,"https://example.com/queued"]]
        """.trimIndent()
        val result = ImageParsing.parseGalleryDl(output)
        assertEquals(2, result.items.size)
        assertFalse(result.items[0].isVideo)
        assertTrue(result.items[1].isVideo)
        assertEquals(2048, result.items[0].width)
        assertEquals(listOf(0, 1), result.items.map { it.index })
        assertEquals("Hello world", result.title)
        assertEquals("bob", result.uploader)
    }

    @Test fun jsonNullsAreNotTurnedIntoTheWordNull() {
        val ytDlp = ImageParsing.parseYtDlpOutput("""{"title":null,"uploader":null,"channel":"chan","thumbnails":[{"url":"https://cdn.example.com/x.jpg","width":null,"height":null}],"formats":null}""")
        assertNull(ytDlp.title)
        assertEquals("chan", ytDlp.uploader)
        assertEquals(1, ytDlp.items.size)
        assertFalse(ytDlp.items[0].isVideo)
        val gallery = ImageParsing.parseGalleryDl("""[[3,"https://a.example.com/x.jpg",{"extension":null,"title":null,"username":null}]]""")
        assertEquals(1, gallery.items.size)
        assertFalse(gallery.items[0].isVideo)
        assertNull(gallery.title)
        assertNull(gallery.uploader)
    }

    @Test fun instagramAndPinterestTryYtDlpFirstOthersTryGalleryDlFirst() {
        assertEquals(ImageParsing.Engine.YT_DLP, ImageParsing.engineOrder("https://www.instagram.com/p/abc/").first())
        assertEquals(ImageParsing.Engine.YT_DLP, ImageParsing.engineOrder("https://www.pinterest.com/pin/1/").first())
        assertEquals(ImageParsing.Engine.GALLERY_DL, ImageParsing.engineOrder("https://x.com/u/status/1").first())
        assertEquals(ImageParsing.Engine.PAGE, ImageParsing.engineOrder("https://example.com/post").last())
    }

    @Test fun onlyInstagramPostLinksCheckPhotosFirst() {
        assertTrue(ImageParsing.preferPhotosFirst("https://www.instagram.com/p/ABC123/"))
        assertFalse(ImageParsing.preferPhotosFirst("https://www.instagram.com/reel/ABC123/"))
        assertFalse(ImageParsing.preferPhotosFirst("https://www.youtube.com/watch?v=abc"))
    }

    @Test fun noVideoErrorsAreTreatedAsPhotoPosts() {
        assertTrue(ImageParsing.looksLikePhotoPost(RuntimeException("ERROR: [Instagram] X: There is no video in this post"), "https://www.instagram.com/p/X/"))
        assertTrue(ImageParsing.looksLikePhotoPost(RuntimeException("ERROR: Unsupported URL: https://www.tiktok.com/@u/photo/1"), "https://www.tiktok.com/@u/photo/1"))
        assertFalse(ImageParsing.looksLikePhotoPost(RuntimeException("Network is unreachable"), "https://www.youtube.com/watch?v=abc"))
    }

    @Test fun pickJsonRoundTripsAndToleratesJunk() {
        val items = listOf(
            ImageItem("https://cdn.example.com/1.jpg", "https://cdn.example.com/1_t.jpg", 1080, 1350, false, 0),
            ImageItem("https://cdn.example.com/3.jpg", "https://cdn.example.com/3_t.jpg", 1080, 1080, false, 2)
        )
        val parsed = ImageParsing.parsePickJson(ImageParsing.toPickJson("Weekend", items))!!
        assertEquals("Weekend", parsed.title)
        assertEquals(listOf(0, 2), parsed.picks.map { it.index })
        assertEquals("https://cdn.example.com/3_t.jpg", parsed.picks[1].thumbUrl)
        assertNull(ImageParsing.parsePickJson(null))
        assertNull(ImageParsing.parsePickJson("not json"))
        assertNull(ImageParsing.parsePickJson(ImageParsing.toPickJson(null, items))?.title)
    }
}
