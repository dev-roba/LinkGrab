package dev.personal.linkgrab.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateLogicTest {
    private val hashUniversal = "a".repeat(64)
    private val hashArm64 = "b".repeat(64)
    private val hashV7 = "c".repeat(64)

    private fun asset(name: String, digest: String? = null) = UpdateLogic.Asset(name, "https://github.com/dev-roba/LinkGrab/releases/download/v0.3.0/$name", 1000, digest)

    private val releaseJson = """
        {"tag_name":"v0.3.0","html_url":"https://github.com/dev-roba/LinkGrab/releases/tag/v0.3.0",
         "body":"## What's new\n- Photos\n\n## SHA-256\n- `LinkGrab-v0.3.0.apk`: `$hashUniversal`\n- `LinkGrab-v0.3.0-arm64-v8a.apk`: `$hashArm64`\n- `LinkGrab-v0.3.0-armeabi-v7a.apk`: `$hashV7`",
         "assets":[
           {"name":"LinkGrab-v0.3.0.apk","browser_download_url":"https://example.com/u.apk","size":120000000,"digest":null},
           {"name":"LinkGrab-v0.3.0-arm64-v8a.apk","browser_download_url":"https://example.com/a64.apk","size":60000000,"digest":null},
           {"name":"LinkGrab-v0.3.0-armeabi-v7a.apk","browser_download_url":"https://example.com/v7.apk","size":55000000,"digest":null},
           {"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","size":10}]}
    """.trimIndent()

    @Test fun newerVersionsAreDetected() {
        assertTrue(UpdateLogic.isNewer("0.2.0", "v0.3.0"))
        assertTrue(UpdateLogic.isNewer("0.9.0", "0.10.0"))
        assertTrue(UpdateLogic.isNewer("0.3", "0.3.1"))
        assertTrue(UpdateLogic.isNewer("0.3.0-rc1", "0.3.0"))
    }

    @Test fun sameOlderOrUnreadableVersionsAreNotUpdates() {
        assertFalse(UpdateLogic.isNewer("0.3.0", "0.3.0"))
        assertFalse(UpdateLogic.isNewer("0.3.0", "v0.2.9"))
        assertFalse(UpdateLogic.isNewer("0.3.0", "0.3.0-rc1"))
        assertFalse(UpdateLogic.isNewer("0.3.0", "latest"))
        assertFalse(UpdateLogic.isNewer("dev", "0.3.0"))
        assertFalse(UpdateLogic.isNewer("0.3.0", ""))
    }

    @Test fun picksTheApkForTheBestMatchingAbi() {
        val assets = listOf(asset("LinkGrab-v0.3.0.apk"), asset("LinkGrab-v0.3.0-arm64-v8a.apk"), asset("LinkGrab-v0.3.0-armeabi-v7a.apk"), asset("notes.txt"))
        assertEquals("LinkGrab-v0.3.0-arm64-v8a.apk", UpdateLogic.pickAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))?.name)
        assertEquals("LinkGrab-v0.3.0-armeabi-v7a.apk", UpdateLogic.pickAsset(assets, listOf("armeabi-v7a", "armeabi"))?.name)
        assertEquals("LinkGrab-v0.3.0.apk", UpdateLogic.pickAsset(assets, listOf("x86_64"))?.name)
    }

    @Test fun noInstallableApkMeansNull() {
        val onlySplits = listOf(asset("LinkGrab-v0.3.0-arm64-v8a.apk"))
        assertNull(UpdateLogic.pickAsset(onlySplits, listOf("x86_64")))
        assertNull(UpdateLogic.pickAsset(listOf(asset("notes.txt")), listOf("arm64-v8a")))
    }

    @Test fun checksumPrefersGithubDigestThenNamedNotesThenLegacyNote() {
        assertEquals(hashArm64, UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0-arm64-v8a.apk", "sha256:${hashArm64.uppercase()}"), "irrelevant"))
        val notes = "- `LinkGrab-v0.3.0-armeabi-v7a.apk`: `$hashV7`\n- `LinkGrab-v0.3.0.apk`: `$hashUniversal`"
        assertEquals(hashV7, UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0-armeabi-v7a.apk"), notes))
        assertEquals(hashUniversal, UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0.apk"), notes))
        // v0.2.0 style: one hash in the note and one universal APK
        assertEquals(hashUniversal, UpdateLogic.checksumFor(asset("LinkGrab-v0.2.0.apk"), "Signed APK for Android 8.0 or newer. SHA-256: $hashUniversal"))
    }

    @Test fun checksumIsNullWhenItCannotBeTrusted() {
        assertNull(UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0-arm64-v8a.apk"), "SHA-256: $hashUniversal"))
        assertNull(UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0.apk"), "no hashes here"))
        assertNull(UpdateLogic.checksumFor(asset("LinkGrab-v0.3.0.apk", "sha256:tooshort"), "no hashes here"))
    }

    @Test fun parsesAFullReleaseForAnArm64Phone() {
        val release = UpdateLogic.parseRelease(releaseJson, listOf("arm64-v8a", "armeabi-v7a"))!!
        assertEquals("v0.3.0", release.tag)
        assertEquals("0.3.0", release.version)
        assertEquals("LinkGrab-v0.3.0-arm64-v8a.apk", release.assetName)
        assertEquals("https://example.com/a64.apk", release.assetUrl)
        assertEquals(60_000_000L, release.assetSize)
        assertEquals(hashArm64, release.sha256)
        assertTrue(release.notes.contains("Photos"))
    }

    @Test fun parsingFailuresGiveNull() {
        assertNull(UpdateLogic.parseRelease("not json", listOf("arm64-v8a")))
        assertNull(UpdateLogic.parseRelease("""{"assets":[]}""", listOf("arm64-v8a")))
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1.0.0","body":null,"assets":[{"name":"notes.txt","browser_download_url":"https://example.com/n"}]}""", listOf("arm64-v8a")))
    }

    @Test fun nullNotesAreFine() {
        val json = """{"tag_name":"v1.0.0","body":null,"assets":[{"name":"LinkGrab-v1.0.0.apk","browser_download_url":"https://example.com/u.apk","size":5}]}"""
        val release = UpdateLogic.parseRelease(json, listOf("arm64-v8a"))!!
        assertEquals("", release.notes)
        assertNull(release.sha256)
    }
}
