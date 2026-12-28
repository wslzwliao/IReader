package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LlmPromptOutputParserTest {
    @Test
    fun parsesYueduJsonPromptAndCharacterCaptions() {
        val result = LlmPromptOutputParser.parse(
            """
            ```json
            {
              "positive": "1girl, silver hair, blue eyes, moonlit garden",
              "negative": "low quality, blurry",
              "aspect": "portrait",
              "index": 12,
              "charCaptions": [
                {"name": "林月", "caption": "1girl, silver hair", "nl": "white dress", "center": {"x": 0.4, "y": 0.6}}
              ]
            }
            ```
            """.trimIndent()
        ).getOrThrow()

        assertEquals("1girl, silver hair, blue eyes, moonlit garden", result.positivePrompt)
        assertEquals("low quality, blurry", result.negativePrompt)
        assertEquals("portrait", result.aspect)
        assertEquals("林月", result.characterCaptions.single().name)
        assertEquals(12, result.paragraphIndex)
        assertTrue(result.characterCaptions.single().caption.contains("white dress"))
        assertEquals(0.4, result.characterCaptions.single().centerX)
        assertEquals(0.6, result.characterCaptions.single().centerY)
    }

    @Test
    fun acceptsLegacyPlainTextPrompt() {
        val result = LlmPromptOutputParser.parse("1girl, long black hair, red eyes").getOrThrow()
        assertEquals("1girl, long black hair, red eyes", result.positivePrompt)
        assertTrue(result.negativePrompt.isEmpty())
    }
}
