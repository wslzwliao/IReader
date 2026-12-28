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
              "charCaptions": [
                {"name": "林月", "caption": "1girl, silver hair, white dress"}
              ]
            }
            ```
            """.trimIndent()
        ).getOrThrow()

        assertEquals("1girl, silver hair, blue eyes, moonlit garden", result.positivePrompt)
        assertEquals("low quality, blurry", result.negativePrompt)
        assertEquals("portrait", result.aspect)
        assertEquals("林月", result.characterCaptions.single().name)
    }

    @Test
    fun acceptsLegacyPlainTextPrompt() {
        val result = LlmPromptOutputParser.parse("1girl, long black hair, red eyes").getOrThrow()
        assertEquals("1girl, long black hair, red eyes", result.positivePrompt)
        assertTrue(result.negativePrompt.isEmpty())
    }
}
