package ru.sirius.biotech

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val searchSeparators = Regex("[^\\p{L}\\p{N}]+")

internal fun normalizeSearchText(value: String) =
    value.lowercase().replace('ё', 'е').replace(searchSeparators, " ").trim()

internal class ParticipantCatalog(
    val people: List<Person>,
    val revision: String = "",
    val total: Int = people.size + 1,
    val reasons: Map<String, String> = emptyMap(),
    val model: String = "",
) {
    private val byId = people.associateBy { it.id }
    val recommended = reasons.keys.mapNotNull(byId::get)
    fun person(id: String) = byId[id]
    val chatPeers = people.mapNotNull(ChatPeer::fromPerson)
    val categories = options(people.map { it.category })
    val organizations = options(people.map { it.org })
    val tags = options(people.flatMap { it.tags })
    private val words = people.map {
        normalizeSearchText("${it.name} ${it.org} ${it.title} ${it.about} ${it.tags.joinToString(" ")}").split(' ')
    }

    private fun options(values: List<String>) = listOf("Все") + values.filter(String::isNotBlank).distinct().sorted()

    suspend fun search(query: String, category: String, organization: String, tag: String): List<Person> =
        withContext(Dispatchers.Default) {
            val terms = normalizeSearchText(query).split(' ').filter(String::isNotBlank).map(::SearchTerm)
            if (terms.isEmpty() && category == "Все" && organization == "Все" && tag == "Все") {
                return@withContext people
            }
            people.filterIndexed { index, person ->
                ensureActive()
                (category == "Все" || person.category == category) &&
                    (organization == "Все" || person.org == organization) &&
                    (tag == "Все" || tag in person.tags) &&
                    terms.all { term -> words[index].any { term.matches(it) } }
            }
        }
}

// Each query owns its scratch buffers. Only cells within the allowed edit distance matter.
internal class SearchTerm(private val text: String) {
    private val limit = if (text.length >= 7) 2 else 1
    private val first = IntArray(text.length + 1)
    private val second = IntArray(text.length + 1)

    fun matches(word: String): Boolean {
        if (word.contains(text)) return true
        if (text.length < 3 || abs(word.length - text.length) > limit) return false
        var previous = first
        var current = second
        for (j in 0..limit) previous[j] = j
        for (i in 1..word.length) {
            val start = maxOf(1, i - limit)
            val end = minOf(text.length, i + limit)
            current[start - 1] = if (start == 1) i else limit + 1
            if (i + limit <= text.length) previous[end] = limit + 1
            var minimum = limit + 1
            for (j in start..end) {
                current[j] = minOf(
                    current[j - 1] + 1, previous[j] + 1,
                    previous[j - 1] + if (word[i - 1] == text[j - 1]) 0 else 1,
                )
                minimum = minOf(minimum, current[j])
            }
            if (minimum > limit) return false
            val swap = previous
            previous = current
            current = swap
        }
        return previous[text.length] <= limit
    }
}
