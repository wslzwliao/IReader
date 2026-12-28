package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CharacterMemoryManagerTest {
    private fun record(
        id: String,
        name: String,
        appearance: String = "",
        personality: String = "",
        locked: Boolean = false,
        aliases: List<String> = emptyList(),
        revisions: List<CharacterMemoryRevision> = emptyList()
    ) = CharacterMemoryRecord(
        id = "memory-$id",
        bookId = "book-1",
        characterId = id,
        name = name,
        aliases = aliases,
        appearance = appearance,
        personality = personality,
        locked = locked,
        revisions = revisions
    )

    @Test
    fun manualEditCanBeRestoredToPreviousValues() {
        val original = record("a", "阿青", appearance = "black hair", personality = "calm")
        val store = CharacterMemoryStore(records = listOf(original))
        val edited = original.copy(appearance = "silver hair", personality = "bold")

        val saved = CharacterMemoryManager.saveProfile(store, edited, timestamp = 100L)
        val revision = saved.records.single().revisions.single()
        assertEquals("black hair", revision.previousAppearance)
        assertEquals("calm", revision.previousPersonality)

        val restored = CharacterMemoryManager.restoreRevision(
            saved, "book-1", "a", revision.id, timestamp = 200L
        )
        assertEquals("black hair", restored.records.single().appearance)
        assertEquals("calm", restored.records.single().personality)
        assertEquals("manual-restore", restored.records.single().revisions.last().source)
    }

    @Test
    fun lockedAppearanceIsNotOverwrittenByManualEdit() {
        val original = record("a", "阿青", appearance = "black hair", locked = true)
        val store = CharacterMemoryStore(records = listOf(original))
        val saved = CharacterMemoryManager.saveProfile(store, original.copy(appearance = "red hair"), 100L)

        assertEquals("black hair", saved.records.single().appearance)
        assertTrue(saved.records.single().locked)
    }

    @Test
    fun mergeKeepsPrimaryIdAndCombinesAliasesAndHistory() {
        val primary = record("a", "阿青", appearance = "black hair", aliases = listOf("青儿"))
        val duplicate = record("b", "青姑娘", personality = "brave", aliases = listOf("阿青姑娘"))
        val store = CharacterMemoryStore(records = listOf(primary, duplicate))

        val merged = CharacterMemoryManager.mergeProfiles(store, "book-1", "a", "b")
        assertEquals(1, merged.records.size)
        assertEquals("a", merged.records.single().characterId)
        assertTrue("青姑娘" in merged.records.single().aliases)
        assertTrue("阿青姑娘" in merged.records.single().aliases)
        assertEquals("brave", merged.records.single().personality)
        assertFalse(merged.records.any { it.characterId == "b" })
    }
    @Test
    fun mergePreservesLockedAppearanceFromDuplicate() {
        val primary = record("a", "阿青", appearance = "black hair", personality = "calm")
        val duplicate = record("b", "青姑娘", appearance = "silver hair", personality = "brave", locked = true)
        val merged = CharacterMemoryManager.mergeProfiles(
            CharacterMemoryStore(records = listOf(primary, duplicate)), "book-1", "a", "b"
        )

        assertEquals("silver hair", merged.records.single().appearance)
        assertTrue(merged.records.single().locked)
        assertTrue(merged.records.single().personality.contains("calm"))
        assertTrue(merged.records.single().personality.contains("brave"))
    }

}
