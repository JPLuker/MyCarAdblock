package io.github.sirionero.mycar.notify

import io.github.sirionero.mycar.notify.NotificationPrivacy.FULL
import io.github.sirionero.mycar.notify.NotificationPrivacy.OFF
import io.github.sirionero.mycar.notify.NotificationPrivacy.PRIVATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What each notification privacy mode lets into the car (see NotificationRedaction). */
class NotificationRedactionTest {

    private val full = CarNotification(
        key = "0|org.thoughtcrime.securesms|7|null|10123",
        id = 42L,
        packageName = "org.thoughtcrime.securesms",
        appLabel = "Signal",
        title = "Anna Rossi",
        text = "Meet at the station at 6",
        postedAt = 1_000L,
        icon = null,
        reply = null,
        lines = listOf(ChatLine("Anna Rossi", "Meet at the station at 6", 1_000L)),
        isGroup = true,
        missedCall = true,
        fromPhone = true,
    )

    @Before
    fun empty() = CarNotifications.clear()

    @Test fun `full shows everything as it came`() {
        assertSame(full, NotificationRedaction.apply(FULL, full))
    }

    @Test fun `off lets nothing through`() {
        assertNull(NotificationRedaction.apply(OFF, full))
    }

    @Test fun `private carries no sender, text, app, lines, actions or call`() {
        val p = NotificationRedaction.apply(PRIVATE, full)!!
        assertEquals(NotificationRedaction.PRIVATE_TITLE, p.title)
        assertEquals(NotificationRedaction.PRIVATE_LABEL, p.appLabel)
        assertEquals(NotificationRedaction.NO_APP, p.packageName)
        assertEquals("", p.text)
        assertTrue(p.lines.isEmpty())
        assertNull(p.icon)
        assertNull(p.reply)
        assertNull(p.markRead)
        assertFalse(p.isGroup)
        assertFalse(p.missedCall)
        assertFalse(p.fromPhone)
        // Nothing of the original's words anywhere in it.
        val all = listOf(p.title, p.appLabel, p.text, p.packageName).joinToString(" ")
        listOf("Anna", "Signal", "station", "securesms").forEach { assertFalse(it, it in all) }
    }

    @Test fun `private keeps the key and post so the phone taking it away still removes it`() {
        val p = NotificationRedaction.apply(PRIVATE, full)!!
        assertEquals(full.key, p.key)
        assertEquals(full.id, p.id)
        CarNotifications.post(p, quiet = false)
        assertEquals(1, CarNotifications.unread.value)
        CarNotifications.gone(full.key)
        assertEquals(0, CarNotifications.unread.value)
    }

    @Test fun `a private notification lands in no app's message list`() {
        CarNotifications.post(NotificationRedaction.apply(PRIVATE, full)!!, quiet = false)
        assertTrue(CarNotifications.history.value.none { it.packageName == full.packageName })
    }

    @Test fun `leaving full or tightening purges, opening up does not`() {
        assertTrue(NotificationRedaction.mustPurge(FULL, PRIVATE))
        assertTrue(NotificationRedaction.mustPurge(FULL, OFF))
        assertTrue(NotificationRedaction.mustPurge(PRIVATE, OFF))
        assertTrue(NotificationRedaction.mustPurge(null, PRIVATE))
        assertFalse(NotificationRedaction.mustPurge(PRIVATE, FULL))
        assertFalse(NotificationRedaction.mustPurge(OFF, FULL))
        assertFalse(NotificationRedaction.mustPurge(PRIVATE, PRIVATE))
    }

    @Test fun `clear takes history, popup and the dot`() {
        CarNotifications.post(full, quiet = false)
        CarNotifications.clear()
        assertTrue(CarNotifications.history.value.isEmpty())
        assertNull(CarNotifications.popup.value)
        assertEquals(0, CarNotifications.unread.value)
    }
}
