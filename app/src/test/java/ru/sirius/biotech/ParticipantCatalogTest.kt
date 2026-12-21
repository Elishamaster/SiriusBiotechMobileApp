package ru.sirius.biotech

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class ParticipantCatalogTest {
    @Test
    fun chatRecipientsExcludeLocalSamplesAndKeepCatalogOrder() {
        val local = Person("Пример", "", "Лаб", "Спикер", "П", Color.Gray, emptyList(), "")
        val first = local.copy(name = "Яна", id = "b".repeat(32), hasRemoteAvatar = true)
        val second = local.copy(name = "Анна", id = "a".repeat(32))
        val catalog = ParticipantCatalog(listOf(first, local, second))
        assertEquals(
            listOf(ChatPeer(first.id, "Яна", "Лаб", true), ChatPeer(second.id, "Анна", "Лаб", false)),
            catalog.chatPeers,
        )
    }

    @Test
    fun combinesNormalizedWordsAndFilters() = runBlocking {
        val speaker = Person("Анна Фёдорова", "Директор", "Лаб", "Спикер", "АФ", Color.Gray,
            listOf("Биотех"), "Поиск партнёров")
        val student = speaker.copy(name = "Антон", category = "Студент", org = "Университет", id = "2")
        val catalog = ParticipantCatalog(listOf(speaker, student))
        assertEquals(listOf(speaker), catalog.search("ФЕДОРОВА, партнеров био", "Все", "Все", "Все"))
        assertEquals(listOf(student), catalog.search("дирктор", "Студент", "Университет", "Биотех"))
        assertEquals(emptyList<Person>(), catalog.search("", "Спикер", "Университет", "Биотех"))
        assertEquals(catalog.people, catalog.search(" - ", "Все", "Все", "Все"))
    }

    @Test
    fun boundedDistanceAgreesWithFullDistanceAcrossRepeatedLookups() {
        val random = Random(23)
        fun word(length: Int) = CharArray(length) { "абв"[random.nextInt(3)] }.concatToString()
        for (length in 1..16) {
            val query = word(length)
            val term = SearchTerm(query)
            repeat(500) {
                val candidate = word((length + random.nextInt(-3, 4)).coerceAtLeast(0))
                val limit = if (length >= 7) 2 else 1
                val expected = query in candidate || (length >= 3 && distance(query, candidate) <= limit)
                assertEquals("$query vs $candidate", expected, term.matches(candidate))
            }
        }
    }

    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val row = IntArray(b.length + 1)
            row[0] = i + 1
            for (j in b.indices) {
                row[j + 1] = minOf(row[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            }
            previous = row
        }
        return previous.last()
    }
}
