package com.hayeco.flipspaces.core

import com.hayeco.flipspaces.core.EmailApps.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmailAppsTest {
    private val gmailMailto = Screen("gmail", "Mailto")
    private val gmailSend = Screen("gmail", "Send")
    private val outlook = Screen("outlook", "Compose")
    private val drive = Screen("drive", "Upload")

    @Test
    fun onlyAppsThatOpenMailtoLinksCount() {
        assertEquals(listOf(gmailSend), EmailApps.screens(listOf(gmailMailto), listOf(drive, gmailSend)))
    }

    @Test
    fun anEmailAppThatTakesNoFilesIsLeftOut() {
        assertEquals(listOf(outlook), EmailApps.screens(listOf(gmailMailto, outlook), listOf(outlook, drive)))
    }

    @Test
    fun eachAppIsListedOnceWithItsMailtoScreenWhereThatTakesFiles() {
        val other = Screen("outlook", "ShareToCalendar")
        assertEquals(
            listOf(outlook, gmailSend),
            EmailApps.screens(listOf(outlook, gmailMailto, Screen("gmail", "Mailto2")), listOf(gmailSend, other, outlook)),
        )
    }

    @Test
    fun theOnlyOneOrTheUsersDefaultOpensWithoutAsking() {
        assertEquals(gmailSend, EmailApps.direct(listOf(gmailSend), "android"))
        assertEquals(outlook, EmailApps.direct(listOf(gmailSend, outlook), "outlook"))
        // Android's "which app" screen when there is no default.
        assertNull(EmailApps.direct(listOf(gmailSend, outlook), "android"))
        assertNull(EmailApps.direct(listOf(gmailSend, outlook), null))
        assertNull(EmailApps.direct(emptyList(), "gmail"))
    }
}
