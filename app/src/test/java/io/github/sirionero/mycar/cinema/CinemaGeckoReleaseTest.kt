package io.github.sirionero.mycar.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the optional Firefox engine may come from: this build's own release, nothing else. */
class CinemaGeckoReleaseTest {

    @Test fun `a release build takes its version's release`() {
        assertEquals("v0.7.4-alpha", CinemaGeckoInstaller.releaseTag(debug = false, versionName = "0.7.4-alpha", versionCode = 99))
    }

    @Test fun `a debug build takes the pre-release of its own Build run`() {
        assertEquals("debug-1234", CinemaGeckoInstaller.releaseTag(debug = true, versionName = "0.7.4-alpha", versionCode = 1234))
    }

    @Test fun `only this repository's downloads for that very tag`() {
        val base = "https://github.com/JPLuker/MyCarAdblock/releases/download/"
        assertTrue(CinemaGeckoInstaller.trustedUrl(base + "debug-1234/myCar-gecko-arm64-v8a.zip", "debug-1234"))
        assertFalse(CinemaGeckoInstaller.trustedUrl(base + "debug-1233/myCar-gecko-arm64-v8a.zip", "debug-1234"))
        assertFalse(CinemaGeckoInstaller.trustedUrl(base + "debug-12345/myCar-gecko-arm64-v8a.zip", "debug-1234"))
        assertFalse(CinemaGeckoInstaller.trustedUrl(base + "debug-1234/../v1/x.zip", "debug-1234"))
        assertFalse(CinemaGeckoInstaller.trustedUrl("https://github.com/someone/else/releases/download/debug-1234/myCar-gecko-arm64-v8a.zip", "debug-1234"))
        assertFalse(CinemaGeckoInstaller.trustedUrl("http://github.com/JPLuker/MyCarAdblock/releases/download/debug-1234/a.zip", "debug-1234"))
    }
}
