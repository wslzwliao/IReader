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
        style: String,
        focus: String = "",
        memory: String = "",
        visualHints: String = ""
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
            "focus" to focus.ifBlank { "自动选择画面重点" },
            "memory" to memory.ifBlank { "（暂无角色连续性记忆）" },
            "visualHints" to visualHints.ifBlank { "（无额外标签提示）" },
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

@Serializable
data class PromptPresetLibrary(
    val version: Int = 1,
    val activePresetId: String = "balanced",
    val presets: List<PromptTemplatePreset> = defaultPromptPresets()
) {
    fun activePreset(): PromptTemplatePreset? =
        presets.firstOrNull { it.name == activePresetId } ?: presets.firstOrNull()

    companion object {
        fun defaults(): PromptPresetLibrary = PromptPresetLibrary()
    }
}

private fun defaultPromptPresets(): List<PromptTemplatePreset> = listOf(
    PromptTemplatePreset(
        name = "balanced",
        blocks = listOf(
            PromptTemplateBlock(
                role = PromptTemplateRole.SYSTEM,
                content = """
你是小说插画分镜师。只依据正文生成可直接用于图像模型的英文绘图提示词。
保持人物外貌连续性，不臆造正文未说明的特征；多人同框且存在女性角色时，让一名女性成为清晰的主视觉主体，其他人物次要；优先突出主体、构图、动作、环境、光线和色彩。
不要输出对白、字幕、解释或思维过程。必须返回 JSON：
{"positive":"英文正向提示词","negative":"英文负向提示词","aspect":"portrait|landscape|square"}。
                """.trimIndent()
            ),
            PromptTemplateBlock(
                role = PromptTemplateRole.USER,
                content = """
画风：{{style}}
焦点要求：{{focus}}
角色档案：
{{characters}}

角色连续性记忆：
{{memory}}

可用英文视觉标签：
{{visualHints}}

相邻上下文：
{{context}}

本次正文：
{{selection}}
                """.trimIndent()
            )
        )
    ),
    PromptTemplatePreset(
        name = "natural",
        blocks = listOf(
            PromptTemplateBlock(
                role = PromptTemplateRole.SYSTEM,
                content = """
你是小说插画分镜师。根据正文输出英文自然语言绘图提示词。
具体描述人物、服装、表情、动作、空间、光线、色彩和镜头；不要补充无依据的细节。
只返回 JSON，包含 positive、negative 和 aspect 字段。
                """.trimIndent(),
                modeFilter = PromptTemplateMode.NATURAL
            ),
            PromptTemplateBlock(
                role = PromptTemplateRole.USER,
                content = """
Style: {{style}}
Focus: {{focus}}
Character references:
{{characters}}
Character continuity:
{{memory}}
English visual tag hints:
{{visualHints}}
Context:
{{context}}
Selected passage:
{{selection}}
                """.trimIndent(),
                modeFilter = PromptTemplateMode.NATURAL
            )
        )
    )
)
