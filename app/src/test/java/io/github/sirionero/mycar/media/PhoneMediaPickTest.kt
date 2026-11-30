package io.github.sirionero.mycar.media

import io.github.sirionero.mycar.media.PhoneMediaPick.Candidate
import io.github.sirionero.mycar.media.PhoneMediaPick.STATE_BUFFERING
import io.github.sirionero.mycar.media.PhoneMediaPick.STATE_NONE
import io.github.sirionero.mycar.media.PhoneMediaPick.STATE_PAUSED
import io.github.sirionero.mycar.media.PhoneMediaPick.STATE_PLAYING
import io.github.sirionero.mycar.media.PhoneMediaPick.STATE_STOPPED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which phone session the car mirrors, when it takes the column, and when it comes back after a close. */
class PhoneMediaPickTest {

    private val own = "io.github.sirionero.mycar"
    private val spotify = "com.spotify.music"
    private val npr = "org.npr.one"

    private fun pick(vararg s: Candidate, blocked: Set<String> = emptySet()) =
        PhoneMediaPick.choose(s.toList(), blocked, own)?.packageName

    @Test fun playingBeatsAPausedSessionListedFirst() {
        assertEquals(spotify, pick(Candidate(npr, STATE_PAUSED, true), Candidate(spotify, STATE_PLAYING, true)))
    }

    @Test fun bufferingBeatsPaused() {
        assertEquals(spotify, pick(Candidate(npr, STATE_PAUSED, true), Candidate(spotify, STATE_BUFFERING, false)))
    }

    @Test fun pausedWithASongStaysShown() {
        assertEquals(spotify, pick(Candidate(spotify, STATE_PAUSED, true)))
    }

    @Test fun pausedWithoutASongIsNothing() {
        assertNull(pick(Candidate(spotify, STATE_PAUSED, false)))
    }

    @Test fun stoppedOrNoneIsNothingEvenWithATitleLeftOver() {
        assertNull(pick(Candidate(spotify, STATE_STOPPED, true), Candidate(npr, STATE_NONE, true)))
    }

    @Test fun myCarsOwnSessionsAreLeftToTheCarPlayer() {
        assertEquals(spotify, pick(Candidate(own, STATE_PLAYING, true), Candidate(spotify, STATE_PAUSED, true)))
        assertNull(pick(Candidate(own, STATE_PLAYING, true)))
    }

    @Test fun blockedAppsNeverShow() {
        assertEquals(npr, pick(Candidate(spotify, STATE_PLAYING, true), Candidate(npr, STATE_PAUSED, true), blocked = setOf(spotify)))
        assertNull(pick(Candidate(spotify, STATE_PLAYING, true), blocked = setOf(spotify)))
    }

    @Test fun systemOrderWinsWithinARank() {
        assertEquals(npr, pick(Candidate(npr, STATE_PLAYING, true), Candidate(spotify, STATE_PLAYING, true)))
    }

    @Test fun mirrorTakesTheColumnWhenTheCarsMusicIsOff() {
        assertTrue(PhoneMediaPick.mirrorWins(Candidate(spotify, STATE_PAUSED, true), carPackage = null, carActive = false, carPlaying = false))
        assertFalse(PhoneMediaPick.mirrorWins(null, carPackage = null, carActive = false, carPlaying = false))
    }

    @Test fun thePlayingCarPlayerKeepsTheColumn() {
        assertFalse(PhoneMediaPick.mirrorWins(Candidate(spotify, STATE_PLAYING, true), carPackage = npr, carActive = true, carPlaying = true))
    }

    @Test fun theSameAppStaysOnTheCarPlayer() {
        assertFalse(PhoneMediaPick.mirrorWins(Candidate(spotify, STATE_PLAYING, true), carPackage = spotify, carActive = true, carPlaying = false))
    }

    @Test fun anotherPhoneAppPlayingTakesOverFromAPausedCarPlayer() {
        assertTrue(PhoneMediaPick.mirrorWins(Candidate(spotify, STATE_PLAYING, true), carPackage = npr, carActive = true, carPlaying = false))
        assertFalse(PhoneMediaPick.mirrorWins(Candidate(spotify, STATE_PAUSED, true), carPackage = npr, carActive = true, carPlaying = false))
    }

    @Test fun firstPlayingSessionReopens() {
        val r = PhonePanelReopen()
        assertTrue(r.update(spotify, playing = true, nowMs = 0))
        assertFalse(r.update(spotify, playing = true, nowMs = 1_000))
    }

    @Test fun pauseAndResumeKeepsTheDriversClose() {
        val r = PhonePanelReopen()
        r.update(spotify, true, 0)
        assertFalse(r.update(spotify, false, 10_000))
        assertFalse(r.update(spotify, true, 20_000))
    }

    @Test fun aShortGapWithoutAnySessionKeepsTheClose() {
        val r = PhonePanelReopen()
        r.update(spotify, true, 0)
        r.update(null, false, 5_000)
        assertFalse(r.update(spotify, true, 8_000))
    }

    @Test fun anotherAppIsANewSession() {
        val r = PhonePanelReopen()
        r.update(spotify, true, 0)
        assertTrue(r.update(npr, true, 1_000))
        assertTrue(r.update(spotify, true, 2_000))
    }

    @Test fun theSameAppAfterALongStopIsANewSession() {
        val r = PhonePanelReopen(newSessionAfterMs = 30_000)
        r.update(spotify, true, 0)
        r.update(spotify, false, 10_000)
        assertFalse(r.update(spotify, false, 30_000))
        assertTrue(r.update(spotify, true, 40_000))
    }

    @Test fun pausedNeverReopens() {
        val r = PhonePanelReopen()
        assertFalse(r.update(spotify, playing = false, nowMs = 0))
    }

    @Test fun aPauseTapShowsAtOnceAndTheSessionTakesOverWhenItAgrees() {
        val p = PlayPress(holdMs = 3_000)
        p.pressed(spotify, wantPlaying = false, nowMs = 0)
        assertFalse(p.shown(spotify, playing = true, nowMs = 500))
        assertFalse(p.shown(spotify, playing = false, nowMs = 900))
        // Agreed once: a later play from the phone itself shows as it is.
        assertTrue(p.shown(spotify, playing = true, nowMs = 1_000))
    }

    @Test fun aTapTheSessionNeverConfirmsGivesWay() {
        val p = PlayPress(holdMs = 3_000)
        p.pressed(spotify, wantPlaying = true, nowMs = 0)
        assertTrue(p.shown(spotify, playing = false, nowMs = 2_999))
        assertFalse(p.shown(spotify, playing = false, nowMs = 3_000))
    }

    @Test fun aTapCountsOnlyForItsApp() {
        val p = PlayPress()
        p.pressed(spotify, wantPlaying = true, nowMs = 0)
        assertFalse(p.shown(npr, playing = false, nowMs = 100))
        assertFalse(p.shown(spotify, playing = false, nowMs = 200))
    }
}
