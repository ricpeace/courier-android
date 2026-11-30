package com.ricmakepeace.courier.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TextPlacesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val leipzig = "Handed to our partner in Leipzig for onward delivery"
    private val vague = "Your parcel is being processed by Speedy"
    private val busy = "Parcel with Arnhem team"

    private fun file() = File(tmp.root, TextPlaces.FILE_NAME)

    @Test fun keepsPlacesAndNoPlaceAcrossInstances() = runBlocking {
        val asked = mutableListOf<String>()
        val ask: suspend (String) -> AiReply<String?> = { t ->
            asked += t
            AiReply.Answered(if (t == leipzig) "Leipzig, Germany" else null)
        }
        val first = TextPlaces(file(), ask)
        assertEquals(mapOf(leipzig to "Leipzig, Germany"), first.places(listOf(leipzig, vague)))

        val second = TextPlaces(file(), ask) // as after the app restarts
        assertEquals(mapOf(leipzig to "Leipzig, Germany"), second.places(listOf(leipzig, vague)))
        // "Names no place" is remembered too, so neither text is asked about again.
        assertEquals(listOf(leipzig, vague), asked)
    }

    @Test fun noAnswerIsNotKept() = runBlocking {
        var reply: AiReply<String?> = AiReply.NotNow
        val asked = mutableListOf<String>()
        val places = TextPlaces(file(), ask = { t -> asked += t; reply })
        assertEquals(emptyMap<String, String>(), places.places(listOf(busy)))
        reply = AiReply.NoAnswer
        assertEquals(emptyMap<String, String>(), places.places(listOf(busy)))
        reply = AiReply.Answered("Arnhem, Netherlands")
        assertEquals(mapOf(busy to "Arnhem, Netherlands"), places.places(listOf(busy)))
        assertEquals(listOf(busy, busy, busy), asked)
    }

    @Test fun asksAboutAFewTextsPerCall() = runBlocking {
        val asked = mutableListOf<String>()
        val places = TextPlaces(file(), ask = { t -> asked += t; AiReply.Answered(null) })
        val texts = (1..8).map { "Update number $it from Speedy" }
        places.places(texts)
        assertEquals(TextPlaces.MAX_ASKS, asked.size)
        places.places(texts)
        assertEquals(8, asked.size)
        assertTrue(asked.toSet() == texts.toSet())
    }

    @Test fun nothingToAskAboutReadsNothing() = runBlocking {
        val places = TextPlaces(file(), ask = { error("not asked") })
        assertEquals(emptyMap<String, String>(), places.places(emptyList()))
    }
}
