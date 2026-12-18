package dev.personal.linkgrab.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageFetcherTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    @Test fun sniffsCommonFormatsFromTheFirstBytes() {
        assertEquals("image/jpeg", ImageFetcher.sniffMime(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10)))
        assertEquals("image/png", ImageFetcher.sniffMime(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertEquals("image/gif", ImageFetcher.sniffMime(ascii("GIF89a....")))
        assertEquals("image/webp", ImageFetcher.sniffMime(ascii("RIFF") + bytes(1, 2, 3, 4) + ascii("WEBPVP8 ")))
        assertEquals("image/avif", ImageFetcher.sniffMime(bytes(0, 0, 0, 0x1C) + ascii("ftypavif")))
        assertEquals("image/heic", ImageFetcher.sniffMime(bytes(0, 0, 0, 0x18) + ascii("ftypheic")))
    }

    @Test fun unknownOrTooShortDataIsNotAnImage() {
        assertNull(ImageFetcher.sniffMime(ascii("<html>not an image")))
        assertNull(ImageFetcher.sniffMime(bytes(0xFF, 0xD8)))
        assertNull(ImageFetcher.sniffMime(ByteArray(0)))
    }

    @Test fun extensionsFollowTheMimeType() {
        assertEquals("jpg", ImageFetcher.extFor("image/jpeg"))
        assertEquals("png", ImageFetcher.extFor("image/png"))
        assertEquals("webp", ImageFetcher.extFor("image/webp"))
        assertEquals("jpg", ImageFetcher.extFor("image/unknown"))
    }

    @Test fun recognisesDirectImageLinksIgnoringQueryAndCase() {
        assertTrue(ImageFetcher.looksLikeImageUrl("https://cdn.example.com/a/b/photo.jpg?w=100&h=100"))
        assertTrue(ImageFetcher.looksLikeImageUrl("https://cdn.example.com/PHOTO.PNG"))
        assertFalse(ImageFetcher.looksLikeImageUrl("https://example.com/gallery/view"))
        assertFalse(ImageFetcher.looksLikeImageUrl("https://example.com/video.mp4"))
        assertFalse(ImageFetcher.looksLikeImageUrl("https://example.com/post?img=a.jpg"))
    }
}
