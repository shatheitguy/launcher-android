package com.shatheitguy.launcher.ui

import com.shatheitguy.launcher.data.ICON_LOOK_AUTO
import com.shatheitguy.launcher.data.ICON_LOOK_DARK
import com.shatheitguy.launcher.data.ICON_LOOK_LIGHT
import org.junit.Assert.assertEquals
import org.junit.Test

class IconLookTest {
    @Test fun automaticFollowsTheSystem() {
        assertEquals(true, iconsDarkFor(ICON_LOOK_AUTO, systemDark = true))
        assertEquals(false, iconsDarkFor(ICON_LOOK_AUTO, systemDark = false))
    }

    @Test fun lightAndDarkIgnoreTheSystem() {
        assertEquals(false, iconsDarkFor(ICON_LOOK_LIGHT, systemDark = true))
        assertEquals(true, iconsDarkFor(ICON_LOOK_DARK, systemDark = false))
    }

    @Test fun unknownValueActsLikeAutomatic() {
        assertEquals(true, iconsDarkFor("something-else", systemDark = true))
    }
}
