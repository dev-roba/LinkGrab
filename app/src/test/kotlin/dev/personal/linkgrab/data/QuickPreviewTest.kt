package dev.personal.linkgrab.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class QuickPreviewTest {
    @Test fun readsOpenGraphTitleAndResolvesRelativeImage() {
        val html = """<html><head><meta property="og:title" content="Don't Stop &amp; Go"><meta property="og:image" content="/img/a.jpg"></head></html>"""
        val result = QuickPreview.parseOpenGraph(html, "https://example.com/post/1")
        assertEquals("Don't Stop & Go", result?.title)
        assertEquals("https://example.com/img/a.jpg", result?.thumbnail)
    }

    @Test fun handlesReversedAttributeOrder() {
        val html = """<meta content="Hello" property="og:title"><meta content="https://cdn.example.com/x.png" name="twitter:image">"""
        val result = QuickPreview.parseOpenGraph(html, "https://example.com/")
        assertEquals("Hello", result?.title)
        assertEquals("https://cdn.example.com/x.png", result?.thumbnail)
    }

    @Test fun returnsNullWithoutTitle() {
        assertNull(QuickPreview.parseOpenGraph("<html><body>nothing here</body></html>", "https://example.com/"))
    }

    @Test fun dropsInsecureThumbnail() {
        val html = """<meta property="og:title" content="T"><meta property="og:image" content="http://insecure.example.com/a.jpg">"""
        assertNull(QuickPreview.parseOpenGraph(html, "https://example.com/")?.thumbnail)
    }

    @Test fun oembedOnlyForKnownFastSites() {
        assertNotNull(QuickPreview.oembedUrl("https://youtu.be/abc"))
        assertNotNull(QuickPreview.oembedUrl("https://www.tiktok.com/@a/video/1"))
        assertNull(QuickPreview.oembedUrl("https://example.com/post"))
        assertNull(QuickPreview.oembedUrl("https://www.instagram.com/p/abc/"))
    }

    @Test fun instagramIsNeverFetched() {
        assertNull(QuickPreview.fetch("https://www.instagram.com/p/abc/"))
    }
}
