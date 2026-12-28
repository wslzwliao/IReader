package ireader.domain.services.characterart

import kotlinx.serialization.Serializable

@Serializable
enum class PromptTemplateRole { SYSTEM, USER, ASSISTANT }
@Serializable
enum class PromptTemplateMode { ALL, TAGS, NATURAL }
@Serializable
enum class PromptTemplateSource { NATIVE, SILLYTAVERN }
@Serializable
enum class PromptTemplatePlacement { BEFORE, AFTER }

@Serializable
data class PromptTemplateBlock(
    val role: PromptTemplateRole,
    val content: String,
    val enabled: Boolean = true,
    val modeFilter: PromptTemplateMode = PromptTemplateMode.ALL,
    val source: PromptTemplateSource = PromptTemplateSource.NATIVE
)

@Serializable
data class PromptTemplatePreset(
    val name: String,
    val blocks: List<PromptTemplateBlock>,
    val sillyTavernPlacement: PromptTemplatePlacement = PromptTemplatePlacement.BEFORE
)

@Serializable
data class CompiledPromptMessage(
    val role: PromptTemplateRole,
    val content: String
)

/** Kotlin port of yuedu promptBuilder's template rendering and SillyTavern block ordering. */
object PromptTemplateCompiler {
    fun compile(
        preset: PromptTemplatePreset,
        mode: PromptTemplateMode,
        selection: String,
        context: String,
        characters: List<NovelCharacterProfile>,
        style: String
    ): List<CompiledPromptMessage> {
        val sillyTavern = preset.blocks.filter { it.source == PromptTemplateSource.SILLYTAVERN }
        val native = preset.blocks.filter { it.source != PromptTemplateSource.SILLYTAVERN }
        val ordered = if (sillyTavern.isEmpty()) {
            preset.blocks
        } else if (preset.sillyTavernPlacement == PromptTemplatePlacement.AFTER) {
            native.filterNot(::isContextOrOutputBlock) +
                sillyTavern +
                native.filter(::isContextOrOutputBlock)
        } else {
            sillyTavern + native
        }

        val characterText = characters.joinToString("\n") {
            "- ${it.name}：${it.appearance}"
        }.ifBlank { "（本段未匹配到固定角色卡，请根据正文描写提取）" }
        val variables = mapOf(
            "selection" to selection,
            "context" to context.ifBlank { "（无额外上下文）" },
            "characters" to characterText,
            "style" to style.ifBlank { "无固定画风词" },
            "mode" to if (mode == PromptTemplateMode.TAGS) "Danbooru 标签模式" else "自然语言描述模式"
        )

        return ordered.asSequence()
            .filter { it.enabled }
            .filter { it.modeFilter == PromptTemplateMode.ALL || it.modeFilter == mode }
            .map { block ->
                CompiledPromptMessage(block.role, render(block.content, variables, mode))
            }
            .filter { it.content.isNotBlank() }
            .toList()
    }

    private fun isContextOrOutputBlock(block: PromptTemplateBlock): Boolean {
        if (block.role == PromptTemplateRole.SYSTEM) return false
        return Regex("\\{\\{\\s*(selection|context)\\s*\\}\\}").containsMatchIn(block.content) ||
            Regex("\"positive\"\\s*:").containsMatchIn(block.content)
    }

    private fun render(
        template: String,
        variables: Map<String, String>,
        mode: PromptTemplateMode
    ): String {
        val natural = mode == PromptTemplateMode.NATURAL
        val conditional = template
            .replace(Regex("\\{\\{#nl\\}\\}([\\s\\S]*?)\\{\\{/nl\\}\\}")) { match ->
                if (natural) match.groupValues[1] else ""
            }
            .replace(Regex("\\{\\{\\^nl\\}\\}([\\s\\S]*?)\\{\\{/nl\\}\\}")) { match ->
                if (natural) "" else match.groupValues[1]
            }
        return Regex("\\{\\{\\s*(\\w+)\\s*\\}\\}")
            .replace(conditional) { match -> variables[match.groupValues[1]] ?: match.value }
            .trim()
    }
}
