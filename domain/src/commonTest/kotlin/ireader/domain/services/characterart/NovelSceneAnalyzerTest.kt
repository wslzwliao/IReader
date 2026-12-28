package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NovelSceneAnalyzerTest {
    @Test
    fun selectsVisualParagraphAndBuildsContext() {
        val paragraphs = listOf(
            "他继续向前走。",
            "少女穿着白色长裙，银色长发垂落肩头，站在月光下的庭院中。",
            "第二天清晨，天气很好。"
        )

        val result = NovelSceneAnalyzer.selectBestScene(
            paragraphs = paragraphs,
            currentParagraphIndex = 1,
            characters = emptyList(),
            bookId = "book-1",
            windowRadius = 1
        )

        assertNotNull(result)
        assertEquals(1, result.paragraphIndex)
        assertTrue(result.text.contains("白色长裙"))
        assertTrue(result.context.isNotBlank())
    }

    @Test
    fun excludesAlreadyUsedAndNearDuplicateParagraphs() {
        val paragraphs = listOf(
            "少女穿着白色长裙，银色长发垂落肩头，站在月光下的庭院中。",
            "少女穿着白色长裙，银色长发垂落肩头，站在月光下的庭院中。",
            "少女身穿红色外套，黑色短发，在热闹的街道上奔跑。"
        )

        val result = NovelSceneAnalyzer.selectBestScene(
            paragraphs = paragraphs,
            currentParagraphIndex = 1,
            characters = emptyList(),
            bookId = "book-1",
            excludedIndices = setOf(0),
            recentTexts = listOf(paragraphs[0]),
            windowRadius = 2
        )

        assertNotNull(result)
        assertEquals(2, result.paragraphIndex)
        assertNull(
            NovelSceneAnalyzer.selectBestScene(
                paragraphs = paragraphs,
                currentParagraphIndex = 1,
                characters = emptyList(),
                bookId = "book-1",
                excludedIndices = setOf(0, 1, 2),
                windowRadius = 2
            )
        )
    }

    @Test
    fun lockedCharacterMemoryDoesNotAcceptAutomaticChanges() {
        val profile = NovelCharacterProfile(
            id = "char-1",
            bookId = "book-1",
            name = "林月",
            appearance = "silver hair, blue eyes"
        )
        val initial = CharacterMemoryManager.upsert(
            store = CharacterMemoryStore(),
            bookId = "book-1",
            character = profile,
            timestamp = 100L,
            appearance = "silver hair, blue eyes"
        )
        val locked = CharacterMemoryManager.setLocked(initial, "book-1", "char-1", true)
        val changed = CharacterMemoryManager.upsert(
            store = locked,
            bookId = "book-1",
            character = profile,
            timestamp = 200L,
            appearance = "black hair, red eyes"
        )

        assertEquals("silver hair, blue eyes", changed.records.single().appearance)
        assertTrue(changed.records.single().locked)
    }
}
