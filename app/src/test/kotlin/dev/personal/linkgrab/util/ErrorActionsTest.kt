package dev.personal.linkgrab.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ErrorActionsTest {
    private val instagram = "https://www.instagram.com/reel/abc/"
    private val youtube = "https://www.youtube.com/watch?v=abc"

    @Test fun instagramWithoutCookiesAsksForLogin() {
        assertEquals(ErrorAction.INSTAGRAM_LOGIN, ErrorActions.forThrowable(RuntimeException("something odd"), instagram, hasInstagramCookies = false))
    }

    @Test fun instagramAuthErrorWithCookiesAsksToRefreshLogin() {
        assertEquals(ErrorAction.INSTAGRAM_LOGIN, ErrorActions.forThrowable(RuntimeException("ERROR: login required"), instagram, hasInstagramCookies = true))
    }

    @Test fun instagramNetworkErrorOffersNothing() {
        assertNull(ErrorActions.forThrowable(RuntimeException("Network is unreachable"), instagram, hasInstagramCookies = false))
    }

    @Test fun brokenExtractorOffersEngineUpdate() {
        assertEquals(ErrorAction.UPDATE_ENGINE, ErrorActions.forThrowable(RuntimeException("ERROR: Unable to extract nsig function"), youtube, hasInstagramCookies = false))
    }

    @Test fun unknownErrorOffersNothing() {
        assertNull(ErrorActions.forThrowable(RuntimeException("disk exploded"), youtube, hasInstagramCookies = false))
    }

    @Test fun galleryDlAuthErrorAsksForInstagramLogin() {
        assertEquals(ErrorAction.INSTAGRAM_LOGIN, ErrorActions.forThrowable(RuntimeException("[instagram][error] AuthRequired: 'sessionid' cookie"), instagram, hasInstagramCookies = true))
    }

    @Test fun actionNamesRoundTrip() {
        ErrorAction.entries.forEach { assertEquals(it, ErrorAction.fromName(it.name)) }
        assertNull(ErrorAction.fromName(null))
        assertNull(ErrorAction.fromName("NOPE"))
    }
}
