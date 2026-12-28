package ireader.domain.services.characterart

import kotlinx.serialization.Serializable

/**
 * Portable character continuity memory, ported from yuedu's characterMemory model.
 * Persistence is intentionally owned by the application/data layer; this class only transforms data.
 */
@Serializable
data class CharacterMemoryRevision(
    val id: String,
    val timestamp: Long,
    val chapterId: String? = null,
    val chapterIndex: Int? = null,
    val source: String = "reader",
    val summary: String = "",
    val appearance: String? = null,
    val personality: String? = null,
    val history: String? = null,
    val status: String? = null,
    val gender: String? = null
)

@Serializable
data class CharacterMemoryRecord(
    val id: String,
    val bookId: String,
    val characterId: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val gender: String = "",
    val appearance: String = "",
    val personality: String = "",
    val history: String = "",
    val status: String = "",
    val locked: Boolean = false,
    val firstSeenChapter: Int? = null,
    val lastSeenChapter: Int? = null,
    val lastSeenAt: Long = 0L,
    val revisions: List<CharacterMemoryRevision> = emptyList()
)

@Serializable
data class CharacterMemoryStore(
    val version: Int = 1,
    val records: List<CharacterMemoryRecord> = emptyList()
)

object CharacterMemoryManager {
    private const val MAX_REVISIONS = 30
    private const val MAX_RECORDS_PER_BOOK = 500

    fun upsert(
        store: CharacterMemoryStore,
        bookId: String,
        character: NovelCharacterProfile,
        chapterId: String? = null,
        chapterIndex: Int? = null,
        source: String = "reader",
        summary: String = "",
        timestamp: Long,
        appearance: String? = null,
        personality: String? = null,
        history: String? = null,
        status: String? = null,
        gender: String? = null
    ): CharacterMemoryStore {
        val index = store.records.indexOfFirst {
            it.bookId == bookId && it.characterId == character.id
        }
        val previous = store.records.getOrNull(index)
        val allowed = if (previous?.locked == true) {
            emptyMap()
        } else {
            mapOf(
                "appearance" to appearance,
                "personality" to personality,
                "history" to history,
                "status" to status,
                "gender" to gender
            )
        }
        fun value(key: String, old: String, fallback: String = ""): String =
            allowed[key] ?: old.ifBlank { fallback }

        val changedValues = allowed.filter { (key, value) ->
            !value.isNullOrBlank() && value != when (key) {
                "appearance" -> previous?.appearance
                "personality" -> previous?.personality
                "history" -> previous?.history
                "status" -> previous?.status
                "gender" -> previous?.gender
                else -> null
            }
        }
        val revision = if (changedValues.isNotEmpty()) {
            CharacterMemoryRevision(
                id = "revision-$timestamp-${character.id}",
                timestamp = timestamp,
                chapterId = chapterId,
                chapterIndex = chapterIndex,
                source = source,
                summary = summary.take(500),
                appearance = changedValues["appearance"],
                personality = changedValues["personality"],
                history = changedValues["history"],
                status = changedValues["status"],
                gender = changedValues["gender"]
            )
        } else null

        val next = CharacterMemoryRecord(
            id = previous?.id ?: "memory-$bookId-${character.id}",
            bookId = bookId,
            characterId = character.id,
            name = character.name,
            aliases = (character.aliases + (previous?.aliases ?: emptyList()))
                .map(String::trim).filter(String::isNotBlank).distinct(),
            gender = value("gender", previous?.gender.orEmpty(), character.gender),
            appearance = value("appearance", previous?.appearance.orEmpty(), character.appearance),
            personality = value("personality", previous?.personality.orEmpty(), character.personality),
            history = value("history", previous?.history.orEmpty(), character.history.ifBlank { character.note }),
            status = value("status", previous?.status.orEmpty(), character.status),
            locked = previous?.locked ?: false,
            firstSeenChapter = previous?.firstSeenChapter ?: chapterIndex,
            lastSeenChapter = chapterIndex ?: previous?.lastSeenChapter,
            lastSeenAt = timestamp,
            revisions = (previous?.revisions.orEmpty() + listOfNotNull(revision)).takeLast(MAX_REVISIONS)
        )

        val updated = store.records.toMutableList()
        if (index >= 0) updated[index] = next else updated.add(next)
        val bounded = updated.groupBy { it.bookId }.values.flatMap { group ->
            group.sortedByDescending { it.lastSeenAt }.take(MAX_RECORDS_PER_BOOK)
        }
        return CharacterMemoryStore(records = bounded)
    }

    fun setLocked(
        store: CharacterMemoryStore,
        bookId: String,
        characterId: String,
        locked: Boolean
    ): CharacterMemoryStore = store.copy(records = store.records.map {
        if (it.bookId == bookId && it.characterId == characterId) it.copy(locked = locked) else it
    })

    fun delete(
        store: CharacterMemoryStore,
        bookId: String,
        characterId: String
    ): CharacterMemoryStore = store.copy(records = store.records.filterNot {
        it.bookId == bookId && it.characterId == characterId
    })

    fun recall(
        store: CharacterMemoryStore,
        bookId: String,
        chapterIndex: Int,
        limit: Int = 20
    ): List<CharacterMemoryRecord> = store.records
        .filter { it.bookId == bookId }
        .sortedWith(
            compareByDescending<CharacterMemoryRecord> { it.locked }
                .thenBy {
                    it.lastSeenChapter?.let { chapter -> kotlin.math.abs(chapterIndex - chapter) }
                        ?: Int.MAX_VALUE
                }
                .thenByDescending { it.lastSeenAt }
        )
        .take(limit.coerceIn(1, 100))

    fun renderContext(records: List<CharacterMemoryRecord>): String = records.joinToString("\n\n") { record ->
        listOfNotNull(
            "【${record.name}】",
            record.aliases.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "别名："),
            record.gender.takeIf(String::isNotBlank)?.let { "性别：$it" },
            record.appearance.takeIf(String::isNotBlank)?.let { "外观：$it" },
            record.personality.takeIf(String::isNotBlank)?.let { "性格：$it" },
            record.history.takeIf(String::isNotBlank)?.let { "经历：$it" },
            record.status.takeIf(String::isNotBlank)?.let { "当前状态：$it" }
        ).joinToString("\n")
    }
}
