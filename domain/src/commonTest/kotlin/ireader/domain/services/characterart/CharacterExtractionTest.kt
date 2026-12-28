package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CharacterExtractionTest {
    @Test
    fun extractsAndMatchesExistingCharacterAliases() {
        val existing = listOf(
            NovelCharacterProfile(
                id = "c1",
                bookId = "b1",
                name = "林月",
                aliases = listOf("月儿"),
                appearance = "silver hair, blue eyes"
            )
        )
        val drafts = CharacterExtraction.parse(
            """
            [
              {
                "name": "林月",
                "aliases": ["月儿", "阿月"],
                "appearance": "silver hair, blue eyes, white dress",
                "status": "站在庭院中"
              }
            ]
            """.trimIndent(),
            existing
        ).getOrThrow()

        assertEquals("c1", drafts.single().matchedExistingId)
        val merged = CharacterExtraction.merge(existing, drafts, "b1")
        assertEquals(1, merged.size)
        assertTrue(merged.single().aliases.contains("阿月"))
        assertTrue(merged.single().appearance.contains("white dress"))
    }
}
