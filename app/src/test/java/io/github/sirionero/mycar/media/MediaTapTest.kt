package io.github.sirionero.mycar.media

import io.github.sirionero.mycar.media.MediaTap.Ask
import io.github.sirionero.mycar.media.MediaTap.Way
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

/** Which button press goes to the phone's player, and what is tried when the player doesn't move. */
class MediaTapTest {

    @Test fun aPlayingSessionGetsPause() {
        assertEquals(Ask.PAUSE, MediaTap.playPauseAsk(STATE_PLAYING, pendingWantsPlaying = null))
    }

    @Test fun aBufferingSessionGetsPauseNotASecondPlay() {
        assertEquals(Ask.PAUSE, MediaTap.playPauseAsk(STATE_BUFFERING, pendingWantsPlaying = null))
    }

    @Test fun pausedStoppedAndUnknownGetPlay() {
        assertEquals(Ask.PLAY, MediaTap.playPauseAsk(STATE_PAUSED, null))
        assertEquals(Ask.PLAY, MediaTap.playPauseAsk(STATE_STOPPED, null))
        assertEquals(Ask.PLAY, MediaTap.playPauseAsk(STATE_NONE, null))
    }

    @Test fun aSecondTapReversesTheFirstEvenIfTheAppIsSlow() {
        // Tapped pause; the app still says playing; tapping again means play.
        assertEquals(Ask.PLAY, MediaTap.playPauseAsk(STATE_PLAYING, pendingWantsPlaying = false))
        assertEquals(Ask.PAUSE, MediaTap.playPauseAsk(STATE_PAUSED, pendingWantsPlaying = true))
    }

    @Test fun playAndPauseAnswerByState() {
        assertTrue(MediaTap.answered(Ask.PLAY, STATE_PLAYING, "a", "a"))
        assertTrue(MediaTap.answered(Ask.PLAY, STATE_BUFFERING, "a", "a"))
        assertFalse(MediaTap.answered(Ask.PLAY, STATE_PAUSED, "a", "a"))
        assertTrue(MediaTap.answered(Ask.PAUSE, STATE_PAUSED, "a", "a"))
        assertFalse(MediaTap.answered(Ask.PAUSE, STATE_PLAYING, "a", "a"))
    }

    @Test fun skipsAnswerByTheSongChanging() {
        assertTrue(MediaTap.answered(Ask.NEXT, STATE_PLAYING, "song 1", "song 2"))
        assertFalse(MediaTap.answered(Ask.PREVIOUS, STATE_PLAYING, "song 1", "song 1"))
    }

    @Test fun waysGoInOrderAndStop() {
        assertEquals(Way.SESSION_KEY, MediaTap.nextWay(Way.CONTROLS, systemKeyReachesIt = false))
        assertEquals(Way.SYSTEM_KEY, MediaTap.nextWay(Way.SESSION_KEY, systemKeyReachesIt = true))
        assertNull(MediaTap.nextWay(Way.SYSTEM_KEY, systemKeyReachesIt = true))
    }

    @Test fun androidsKeyIsSkippedWhenItWouldReachAnotherApp() {
        assertNull(MediaTap.nextWay(Way.SESSION_KEY, systemKeyReachesIt = false))
    }

    @Test fun retriesUseExplicitKeysNotTheToggle() {
        assertEquals(126, MediaTap.keyCode(Ask.PLAY))
        assertEquals(127, MediaTap.keyCode(Ask.PAUSE))
        assertEquals(87, MediaTap.keyCode(Ask.NEXT))
        assertEquals(88, MediaTap.keyCode(Ask.PREVIOUS))
    }

    @Test fun skipsWaitLongerThanPlayPause() {
        assertTrue(MediaTap.checkAfter(Ask.NEXT) > MediaTap.checkAfter(Ask.PAUSE))
    }
}
