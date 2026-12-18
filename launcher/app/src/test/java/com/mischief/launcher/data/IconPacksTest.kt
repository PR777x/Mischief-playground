package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconPacksTest {
    @Test
    fun readsComponentsTheWayPacksWriteThem() {
        assertEquals("com.app/com.app.Main", IconPacks.componentKey("ComponentInfo{com.app/com.app.Main}"))
        assertEquals("com.app/com.app.ui.Home", IconPacks.componentKey("ComponentInfo{com.app/.ui.Home}"))
        assertEquals("com.app/com.app.Main", IconPacks.componentKey(" ComponentInfo{ com.app / com.app.Main } "))
    }

    @Test
    fun skipsEntriesThatAreNotComponents() {
        assertNull(IconPacks.componentKey("ComponentInfo{}"))
        assertNull(IconPacks.componentKey("ComponentInfo{com.app}"))
        assertNull(IconPacks.componentKey("ComponentInfo{com.app/}"))
        assertNull(IconPacks.componentKey("ComponentInfo{/com.app.Main}"))
        assertNull(IconPacks.componentKey(":LAUNCHER_ACTION_APP_DRAWER"))
    }
}
