package com.ricmakepeace.courier.data

import com.ricmakepeace.courier.data.PlaceLookup.Entry
import com.ricmakepeace.courier.data.PlaceLookup.Found
import com.ricmakepeace.courier.data.PlaceLookup.Missed
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceLookupTrimTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day
    private val p = listOf(GeoPoint(51.5, -0.1))

    @Test fun underTheLimitKeepsEverythingButExpiredMisses() {
        val map: MutableMap<String, Entry> = mutableMapOf(
            "a" to Found(p, 0),
            "fresh miss" to Missed(now - day),
            "old miss" to Missed(now - 4 * day),
        )
        PlaceLookup.trim(map, now, max = 10)
        assertEquals(setOf("a", "fresh miss"), map.keys)
    }

    @Test fun overTheLimitDropsMissesThenLeastRecentlyUsed() {
        val map: MutableMap<String, Entry> = mutableMapOf(
            "used long ago" to Found(p, now - 50 * day),
            "used today" to Found(p, now),
            "used last week" to Found(p, now - 7 * day),
            "miss" to Missed(now),
        )
        PlaceLookup.trim(map, now, max = 2)
        assertEquals(setOf("used today", "used last week"), map.keys)
    }

    @Test fun neverGrowsPastTheCap() {
        val map: MutableMap<String, Entry> = (1..PlaceLookup.MAX_CACHE_ENTRIES + 50)
            .associate { "place $it" to (Found(p, it.toLong()) as Entry) }.toMutableMap()
        PlaceLookup.trim(map, now)
        assertEquals(PlaceLookup.MAX_CACHE_ENTRIES, map.size)
        assertEquals(false, "place 1" in map) // oldest went first
        assertEquals(true, "place ${PlaceLookup.MAX_CACHE_ENTRIES + 50}" in map)
    }
}
