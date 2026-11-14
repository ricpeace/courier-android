package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StringsTest {
    @Test fun squashSpacesJoinsRunsOfWhitespaceWithoutTrimming() {
        assertEquals(" a b c ", "  a \t b\n\nc  ".squashSpaces())
        assertEquals("abc", "abc".squashSpaces())
        // A no-break space isn't whitespace to the regex, so it stays.
        assertEquals("a b", "a b".squashSpaces())
    }
}
