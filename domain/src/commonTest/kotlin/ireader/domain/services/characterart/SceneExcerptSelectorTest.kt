package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SceneExcerptSelectorTest {
    @Test
    fun extractsEnglishVisualHintsFromChineseText() {
        val hints = SceneExcerptSelector.extractTagHints("少女站在月光下的庭院中，银色长发随风飘动。")
        assertTrue(hints.contains("moonlight"))
        assertTrue(hints.contains("courtyard"))
        assertTrue(hints.contains("silver hair"))
    }

    @Test
    fun trimsSceneToVisualAnchorAndRemovesDialogueNoise() {
        val result = SceneExcerptSelector.selectPassingExcerpt(
            text = "她说：“我们走吧。”少女穿着白色长裙，银色长发垂落肩头，站在月光下的庭院中。远处传来脚步声。",
            directCharacters = emptyList(),
            requireFemaleSubject = true
        )
        assertTrue(result.text.contains("白色长裙"))
        assertTrue(result.text.contains("月光"))
        assertTrue(result.text.length < 100)
    }

    @Test
    fun dialogueRemovalKeepsShortUsefulText() {
        val original = "她说：“走吧。”"
        assertEquals(original, SceneExcerptSelector.stripDialogueQuotes(original))
    }
}
