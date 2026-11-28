package com.umuieme.videowebbrowser.data.history

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [HistoryDao] for JVM tests. Mimics Room: ids count up, a duplicate url is rejected. */
class FakeHistoryDao : HistoryDao {
    private val table = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private var nextId = 1L

    /** Number of [search] calls, so tests can check that browsing never queries. */
    var searchCalls = 0
        private set

    val rows: List<HistoryEntry> get() = newestFirst(table.value)

    override suspend fun get(url: String): HistoryEntry? = table.value.firstOrNull { it.url == url }

    override suspend fun insert(entry: HistoryEntry): Long {
        check(table.value.none { it.url == entry.url }) { "UNIQUE constraint failed: history.url" }
        val id = nextId++
        table.value = table.value + entry.copy(id = id)
        return id
    }

    override suspend fun update(entry: HistoryEntry) {
        table.value = table.value.map { if (it.id == entry.id) entry else it }
    }

    override suspend fun updateTitle(url: String, title: String) {
        table.value = table.value.map { if (it.url == url) it.copy(title = title) else it }
    }

    override fun observeRecent(limit: Int): Flow<List<HistoryEntry>> = table.map { newestFirst(it).take(limit) }

    override suspend fun recent(limit: Int): List<HistoryEntry> = newestFirst(table.value).take(limit)

    override suspend fun search(pattern: String, limit: Int): List<HistoryEntry> {
        searchCalls++
        val matcher = likeMatcher(pattern)
        return newestFirst(table.value).filter { matcher.matches(it.url) || matcher.matches(it.title.orEmpty()) }.take(limit)
    }

    override suspend fun delete(id: Long) {
        table.value = table.value.filterNot { it.id == id }
    }

    override suspend fun clear() {
        table.value = emptyList()
    }

    override suspend fun prune(keep: Int) {
        val kept = newestFirst(table.value).take(keep).map { it.id }.toSet()
        table.value = table.value.filter { it.id in kept }
    }

    private fun newestFirst(list: List<HistoryEntry>) =
        list.sortedWith(compareByDescending<HistoryEntry> { it.lastVisitedAt }.thenByDescending { it.id })
}

/** SQLite LIKE with `ESCAPE '\'`: `%` any text, `_` any one character, `\x` the character x; case-insensitive. */
internal fun likeMatcher(pattern: String): Regex {
    val regex = StringBuilder()
    var index = 0
    while (index < pattern.length) {
        when (val char = pattern[index]) {
            '\\' -> {
                index++
                regex.append(Regex.escape(pattern[index].toString()))
            }
            '%' -> regex.append(".*")
            '_' -> regex.append(".")
            else -> regex.append(Regex.escape(char.toString()))
        }
        index++
    }
    return Regex(regex.toString(), setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
}
