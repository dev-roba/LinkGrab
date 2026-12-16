package dev.personal.linkgrab.data

import dev.personal.linkgrab.model.AudioFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormatSelectorTest {
    @Test fun instagramFormatIsBaPlusBv() {
        assertEquals("ba+bv", FormatSelector.instagramVideoFormat())
    }

    @Test fun videoFormatRespectsQualityCeiling() {
        assertEquals(
            "bv*[vcodec^=avc1][height<=720]+ba[ext=m4a]/b[ext=mp4][height<=720]",
            FormatSelector.videoFormat(720)
        )
    }

    @Test fun audioFormatPrefersPureAudioThenFallsBack() {
        // Relaxed so audio extraction still works when no audio-only stream exists.
        assertEquals("ba/bestaudio/b", FormatSelector.audioFormat(AudioFormat.MP3))
        assertEquals("ba/bestaudio/b", FormatSelector.audioFormat(AudioFormat.M4A))
    }

    @Test fun audioPostProcessorArgsMatchChosenFormat() {
        assertEquals(listOf("-x", "--audio-format", "mp3", "--audio-quality", "0"), FormatSelector.audioPostProcessorArgs(AudioFormat.MP3))
        assertEquals(listOf("-x", "--audio-format", "m4a", "--audio-quality", "0"), FormatSelector.audioPostProcessorArgs(AudioFormat.M4A))
    }

    @Test fun instagramUrlsAreDetected() {
        assertTrue(FormatSelector.isInstagramUrl("https://www.instagram.com/reel/ABC123/"))
        assertTrue(FormatSelector.isInstagramUrl("https://instagram.com/p/XYZ"))
        assertTrue(FormatSelector.isInstagramUrl("https://instagr.am/p/XYZ/"))
    }

    @Test fun nonInstagramUrlsAreNotDetected() {
        assertFalse(FormatSelector.isInstagramUrl("https://www.youtube.com/watch?v=abc"))
        assertFalse(FormatSelector.isInstagramUrl("https://example.com"))
        assertFalse(FormatSelector.isInstagramUrl("http://youtube.com"))
        assertFalse(FormatSelector.isInstagramUrl(""))
        assertFalse(FormatSelector.isInstagramUrl(null))
    }
}