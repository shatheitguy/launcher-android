package com.shatheitguy.launcher.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloneFilterTest {
    @Test fun messagingAppsAreKept() {
        assertTrue(CloneFilter.isMessaging("com.whatsapp", "WhatsApp"))
        assertTrue(CloneFilter.isMessaging("org.telegram.messenger", "Telegram"))
        assertTrue(CloneFilter.isMessaging("com.facebook.orca", "Messenger"))
        assertTrue(CloneFilter.isMessaging("org.thoughtcrime.securesms", "Signal"))
    }

    @Test fun otherClonesAreHidden() {
        assertFalse(CloneFilter.isMessaging("com.motorola.camera5", "Camera"))
        assertFalse(CloneFilter.isMessaging("com.android.vending", "Play Store"))
        assertFalse(CloneFilter.isMessaging("com.files.shatheitguy", "Files"))
        assertFalse(CloneFilter.isMessaging("com.calender.shatheitguy", "Calender"))
        // The phone's own SMS app isn't what Dual apps are for.
        assertFalse(CloneFilter.isMessaging("com.messages.shatheitguy", "Messages"))
        assertFalse(CloneFilter.isMessaging("com.google.android.apps.messaging", "Messages"))
    }
}
