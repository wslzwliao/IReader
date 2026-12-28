package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PromptTemplateCompilerTest {
    @Test
    fun rendersVariablesAndModeConditionals() {
        val preset = PromptTemplatePreset(
            name = "test",
            blocks = listOf(
                PromptTemplateBlock(
                    role = PromptTemplateRole.SYSTEM,
                    content = "Create image. {{#nl}}Natural language{{/nl}}{{^nl}}Tag mode{{/nl}}"
                ),
                PromptTemplateBlock(
                    role = PromptTemplateRole.USER,
                    content = "Selection: {{selection}}; Context: {{context}}; Style: {{style}}"
                )
            )
        )

        val messages = PromptTemplateCompiler.compile(
            preset = preset,
            mode = PromptTemplateMode.TAGS,
            selection = "她站在窗边",
            context = "雨夜",
            characters = emptyList(),
            style = "anime"
        )

        assertEquals(2, messages.size)
        assertTrue(messages[0].content.contains("Tag mode"))
        assertTrue(messages[1].content.contains("她站在窗边"))
        assertTrue(messages[1].content.contains("anime"))
    }

    @Test
    fun recoversAnUnclosedJsonObject() {
        val recovered = PromptResponseRecovery.closeTruncatedJson(
            """{"positive":"1girl, silver hair","negative":"blur"""
        )
        assertTrue(recovered.endsWith("}"))
        assertTrue(LlmPromptOutputParser.parse(recovered).isSuccess)
    }
}
