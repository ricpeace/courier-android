package com.ricmakepeace.courier.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CacheFilesTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun file() = File(tmp.root, "cache.json")

    @Test fun readJsonFileTreatsMissingOrDamagedFilesAsEmpty() {
        assertNull(readJsonFile(file()) { it.getInt("v") })
        file().writeText("{not json")
        assertNull(readJsonFile(file()) { it.getInt("v") })
        file().writeText("""{"v":1}""")
        assertNull("a parse that throws counts as unreadable", readJsonFile(file()) { it.getString("missing") })
        assertEquals(1, readJsonFile(file()) { it.getInt("v") })
    }

    @Test fun versionedJsonRoundTrips() {
        writeFileAtomically(file(), versionedJson().put("text", "hi").toString())
        assertEquals(1 to "hi", readJsonFile(file()) { it.getInt("v") to it.getString("text") })
        assertEquals(2, versionedJson(2).getInt("v"))
    }

    @Test fun fileMemoReadsAgainOnlyWhenTheFileChanges() = runBlocking {
        var reads = 0
        val memo = FileMemo(file()) { reads++; if (it.exists()) it.readText() else null }

        assertNull(memo.get())
        assertNull(memo.get())
        assertEquals("a missing file is read once", 1, reads)

        writeFileAtomically(file(), "one")
        assertEquals("one", memo.get())
        assertEquals("one", memo.get())
        assertEquals(2, reads)

        // Same length, and possibly the same millisecond: a new file all the same.
        writeFileAtomically(file(), "two")
        assertEquals("two", memo.get())
        assertEquals(3, reads)

        file().delete()
        assertNull(memo.get())
        assertEquals(4, reads)
    }
}
