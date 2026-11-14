package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShortcutTest {

    @Test
    fun publishedOnlyWhileConnected() {
        assertEquals(listOf(AppShortcut.ADD, AppShortcut.SCAN), AppShortcut.published(connected = true))
        assertEquals(emptyList<AppShortcut>(), AppShortcut.published(connected = false))
    }

    @Test
    fun actionsMapBackToShortcuts() {
        assertEquals(AppShortcut.ADD, AppShortcut.forAction("com.ricmakepeace.courier.action.ADD"))
        assertEquals(AppShortcut.SCAN, AppShortcut.forAction("com.ricmakepeace.courier.action.SCAN"))
        assertNull(AppShortcut.forAction("android.intent.action.MAIN"))
        assertNull(AppShortcut.forAction(null))
    }

    @Test
    fun labelsFitTheLauncher() {
        for (s in AppShortcut.entries) {
            assertTrue(s.shortLabel, s.shortLabel.length <= 10)
            assertTrue(s.longLabel, s.longLabel.length <= 25)
        }
        assertEquals(AppShortcut.entries.size, AppShortcut.entries.map { it.id }.toSet().size)
        assertEquals(listOf(0, 1), listOf(AppShortcut.ADD.rank, AppShortcut.SCAN.rank))
    }
}
