package ireader.domain.services.characterart

import ireader.domain.usecases.translate.TranslationEnginesManager

/**
 * Generates image prompts from chapter text using the configured translation engine.
 * Lives in `:domain` since it only depends on `TranslationEnginesManager`.
 */
class ChapterArtPromptGenerator(
    private val translationEnginesManager: TranslationEnginesManager
) {
    companion object {
        private const val MAX_INPUT_CHARS = 15000

        private val SYSTEM_PROMPT = """
You are an expert at analyzing novel chapters and creating detailed image generation prompts.

Your task:
1. Read the chapter text provided
2. Identify the most visually interesting element - either:
   - A character's appearance (face, clothing, distinctive features)
   - A dramatic scene or moment
   - A setting or location
3. Generate a detailed image prompt suitable for AI image generation

Rules:
- Focus on VISUAL details only
- Be specific about colors, lighting, mood, style
- Include art style suggestions (digital art, anime, realistic, etc.)
- Keep the prompt under 200 words
- Do NOT include any dialogue or text in the prompt
- Make it suitable for character portrait or scene illustration

Output format:
Return ONLY the image prompt, nothing else. No explanations, no prefixes.
        """.trimIndent()
    }

    fun cleanChapterText(rawText: String): String {
        var text = rawText
        text = text.replace(Regex("^Chapter\\s*\\d+[:\\s]*", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("^Part\\s*\\d+[:\\s]*", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("\\s{3,}"), "\n\n")
        text = text.replace(Regex("https?://\\S+"), "")
        text = text.replace(Regex("(?s)\\[A/N:.*?\\]"), "")
        text = text.replace(Regex("(?s)\\(Author's Note:.*?\\)"), "")
        text = text.replace(Regex("(?s)\\[TL:.*?\\]"), "")
        text = text.replace(Regex("(?s)\\[TN:.*?\\]"), "")
        text = text.trim()
        if (text.length > MAX_INPUT_CHARS) {
            val firstPart = text.take(MAX_INPUT_CHARS / 2)
            val lastPart = text.takeLast(MAX_INPUT_CHARS / 2)
            text = "$firstPart\n\n[...]\n\n$lastPart"
        }
        return text
    }

    suspend fun generateImagePrompt(
        chapterText: String,
        bookTitle: String,
        chapterTitle: String,
        preferredFocus: PromptFocus = PromptFocus.AUTO
    ): Result<GeneratedPromptResult> {
        val cleanedText = cleanChapterText(chapterText)
        if (cleanedText.length < 100) {
            return Result.failure(Exception("Chapter text is too short to analyze"))
        }

        val focusInstruction = when (preferredFocus) {
            PromptFocus.CHARACTER -> "Focus on describing a CHARACTER from this chapter."
            PromptFocus.SCENE -> "Focus on describing a SCENE or MOMENT from this chapter."
            PromptFocus.SETTING -> "Focus on describing the SETTING or LOCATION from this chapter."
            PromptFocus.AUTO -> "Choose the most visually interesting element (character, scene, or setting)."
        }

        val userPrompt = """
Book: "$bookTitle"
Chapter: "$chapterTitle"

$focusInstruction

Chapter text:
---
$cleanedText
---

Generate an image prompt based on this chapter.
        """.trimIndent()

        return try {
            val result = translationEnginesManager.generateContent(
                systemPrompt = SYSTEM_PROMPT,
                userPrompt = userPrompt,
                temperature = 0.7f,
                maxTokens = 500
            )
            result.map { generatedPrompt ->
                GeneratedPromptResult(
                    imagePrompt = generatedPrompt.trim(),
                    bookTitle = bookTitle,
                    chapterTitle = chapterTitle,
                    focus = preferredFocus
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    /**
     * Generate a scene-focused prompt with character cards and continuity memory.
     * The response parser accepts both yuedu's JSON format and legacy plain text prompts.
     */
    suspend fun generateScenePrompt(
        selection: String,
        context: String = "",
        matchedCharacters: List<NovelCharacterProfile> = emptyList(),
        memoryContext: String = "",
        styleHint: String = "",
        preferredFocus: PromptFocus = PromptFocus.AUTO,
        promptPreset: PromptTemplatePreset? = null,
        promptMode: PromptTemplateMode = PromptTemplateMode.TAGS,
        lexicon: VisualSceneLexicon = VisualSceneLexicon.defaults()
    ): Result<ScenePromptResult> {
        val cleanSelection = cleanChapterText(selection)
        if (cleanSelection.length < 16) {
            return Result.failure(IllegalArgumentException("选取的正文太短，无法分析场景"))
        }

        val focusInstruction = when (preferredFocus) {
            PromptFocus.CHARACTER -> "优先表现角色外貌、服饰和姿态。"
            PromptFocus.SCENE -> "优先表现人物互动、动作和现场环境。"
            PromptFocus.SETTING -> "优先表现地点、空间结构、天气和光线。"
            PromptFocus.AUTO -> "选择最有画面感且信息明确的主体与瞬间。"
        }
        val characterText = matchedCharacters.joinToString("\n") { character ->
            "- ${character.name}（别名：${character.aliases.joinToString("、")}）：${character.appearance}"
        }.ifBlank { "（没有匹配到已有角色卡，请只依据正文描写）" }

        val systemPrompt = """
你是小说插画分镜师和 AI 绘图提示词编写助手。
根据用户提供的正文片段、相邻上下文、角色档案和记忆，生成准确且可直接用于图像模型的提示词。
要求：
1. 只描述正文明确支持的可视信息，不臆造人物身份、服装、发色、瞳色或动作。
2. 优先保持角色档案中的固定外貌；若正文明确出现服饰或状态变化，以当前正文为准。
3. 提示词突出主体、构图、景别、动作、环境、光线、色彩和情绪，不要写对白、字幕或解释。
4. 不要把比喻中的喻体当成真实画面内容。
5. positive 和 negative 分开；positive 使用英文，negative 可使用英文。
6. 只返回 JSON：{"positive":"...","negative":"...","aspect":"portrait|landscape|square","charCaptions":[{"name":"...","caption":"...","negative":""}]}。
7. 多人同框时，若正文明确存在女性角色，优先让一名女性角色成为清晰的主视觉主体，其他人物作为次要角色；不要虚构女性角色或性别。
8. charCaptions 仅在画面中有多个明确角色且模型需要独立角色描述时返回。
        """.trimIndent()

        val userPrompt = """
焦点要求：$focusInstruction
画风要求：${styleHint.ifBlank { "根据作品内容选择合适的插画风格" }}

【角色档案】
$characterText

【角色连续性记忆】
${memoryContext.ifBlank { "（暂无记忆）" }}

【相邻上下文】
${context.ifBlank { "（无）" }}

【本次选取正文】
$cleanSelection

【可用英文视觉标签提示】
${if (promptMode == PromptTemplateMode.TAGS && lexicon.enableTagHints) {
            SceneExcerptSelector.extractTagHints("$cleanSelection $context").joinToString(", ")
                .ifBlank { "（无额外标签提示）" }
        } else {
            "（当前模式不使用标签提示）"
        }}
        """.trimIndent()

        val compiledMessages = promptPreset?.let { preset ->
            PromptTemplateCompiler.compile(
                preset = preset,
                mode = promptMode,
                selection = cleanSelection,
                context = context,
                characters = matchedCharacters,
                style = styleHint,
                focus = focusInstruction,
                memory = memoryContext,
                visualHints = if (promptMode == PromptTemplateMode.TAGS && lexicon.enableTagHints) {
                    SceneExcerptSelector.extractTagHints("$cleanSelection $context").joinToString(", ")
                } else ""
            )
        }.orEmpty()
        val customSystem = compiledMessages
            .filter { it.role == PromptTemplateRole.SYSTEM }
            .joinToString("\n") { it.content }
        val customUser = compiledMessages
            .filter { it.role != PromptTemplateRole.SYSTEM }
            .joinToString("\n") { it.content }
        val finalSystemPrompt = customSystem.ifBlank { systemPrompt }
        val finalUserPrompt = customUser.ifBlank { userPrompt }

        return try {
            val response = translationEnginesManager.generateContent(
                systemPrompt = finalSystemPrompt,
                userPrompt = finalUserPrompt,
                temperature = 0.5f,
                maxTokens = 900
            )
            response.fold(
                onSuccess = { LlmPromptOutputParser.parse(it) },
                onFailure = { Result.failure(it) }
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }


    /** Extract or update named character profiles from novel text. */
    suspend fun extractCharacters(
        novelText: String,
        existingCharacters: List<NovelCharacterProfile>,
        naturalLanguageMode: Boolean = false
    ): Result<List<ExtractedCharacterDraft>> {
        val cleanText = cleanChapterText(novelText).take(12000)
        if (cleanText.length < 80) {
            return Result.failure(IllegalArgumentException("正文太短，无法提取角色档案"))
        }
        return try {
            val response = translationEnginesManager.generateContent(
                systemPrompt = CharacterExtraction.buildSystemPrompt(naturalLanguageMode),
                userPrompt = CharacterExtraction.buildUserPrompt(cleanText, existingCharacters),
                temperature = 0.2f,
                maxTokens = 1400
            )
            response.fold(
                onSuccess = { CharacterExtraction.parse(it, existingCharacters) },
                onFailure = { Result.failure(it) }
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

}

enum class PromptFocus {
    AUTO,
    CHARACTER,
    SCENE,
    SETTING
}

data class GeneratedPromptResult(
    val imagePrompt: String,
    val bookTitle: String,
    val chapterTitle: String,
    val focus: PromptFocus,
    val negativePrompt: String = "",
    val aspect: String? = null,
    val characterCaptions: List<CharacterPromptCaption> = emptyList()
)
