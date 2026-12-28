package ireader.domain.services.characterart

/**
 * Kotlin port of yuedu's local scene-selection responsibilities.
 *
 * This layer is deliberately provider-independent: it ranks novel paragraphs before an LLM
 * or image provider is called, and can be used by both manual selection and chapter automation.
 */
data class NovelCharacterProfile(
    val id: String,
    val bookId: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val appearance: String = "",
    val gender: String = "",
    val personality: String = "",
    val history: String = "",
    val status: String = "",
    val note: String = ""
)

data class NovelSceneCandidate(
    val paragraphIndex: Int,
    val text: String,
    val context: String = "",
    val matchedCharacters: List<NovelCharacterProfile> = emptyList(),
    val score: Int = 0,
    val rejectionReason: String? = null
) {
    val eligible: Boolean get() = rejectionReason == null
}

data class NovelSceneSelectionConfig(
    val minimumTextLength: Int = 24,
    val maximumContextCharacters: Int = 1200,
    val recentSimilarityThreshold: Double = 0.72,
    val preferFemaleCharacters: Boolean = false
)

object NovelSceneAnalyzer {
    private val nonScenePrefixes = listOf(
        "作者有话", "作者的话", "求收藏", "求推荐", "求月票", "感谢打赏",
        "系统提示", "获得经验", "生命值", "魔法值", "等级："
    )
    private val femaleHints = listOf(
        "女", "少女", "小姐", "姑娘", "夫人", "姐姐", "妹妹", "公主", "仙子",
        "学姐", "学妹", "师姐", "师妹", "妻", "母亲", "她"
    )
    private val maleHints = listOf(
        "男", "少年", "男人", "男子", "男孩", "大叔", "老者", "师兄", "师弟",
        "哥哥", "弟弟", "少爷", "公子", "王爷", "父亲", "他"
    )
    private val visualHints = listOf(
        "穿着", "身穿", "衣裙", "长发", "短发", "发丝", "眼眸", "眼睛", "脸颊",
        "身影", "站在", "坐在", "走来", "抬起", "低头", "微笑", "皱眉", "握着",
        "抱着", "阳光", "月光", "灯光", "雨水", "血迹", "雪地", "房间", "街道",
        "裙", "长袍", "盔甲", "白发", "黑发", "红发", "蓝发"
    )
    private val dialogueMarks = listOf('“', '”', '「', '」', '『', '』', '"')

    fun cleanNovelText(text: String): String = text
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("https?://\\S+"), " ")
        .trim()

    fun matchCharacters(
        text: String,
        characters: List<NovelCharacterProfile>,
        bookId: String
    ): List<NovelCharacterProfile> = characters.filter { character ->
        (character.bookId.isBlank() || character.bookId == bookId) &&
            (listOf(character.name) + character.aliases)
                .filter(String::isNotBlank)
                .any(text::contains)
    }

    fun scoreParagraph(
        text: String,
        matchedCharacters: List<NovelCharacterProfile> = emptyList(),
        config: NovelSceneSelectionConfig = NovelSceneSelectionConfig()
    ): NovelSceneCandidate {
        val clean = cleanNovelText(text)
        fun rejected(reason: String) = NovelSceneCandidate(
            paragraphIndex = -1,
            text = clean,
            matchedCharacters = matchedCharacters,
            rejectionReason = reason
        )

        if (clean.length < config.minimumTextLength) return rejected("段落过短")
        if (nonScenePrefixes.any { clean.startsWith(it) } || Regex("^第[一二三四五六七八九十百千万零0-9]+[章节卷回]").containsMatchIn(clean)) return rejected("标题、系统提示或作者注")

        val dialogueLength = clean.count { it in dialogueMarks }
        val dialogueRatio = dialogueLength.toDouble() / clean.length.coerceAtLeast(1)
        val hasFemale = matchedCharacters.any(::isProbablyFemale) || femaleHints.any(clean::contains)
        val hasMale = maleHints.any(clean::contains)
        if (config.preferFemaleCharacters && !hasFemale) return rejected("未检测到女性角色")
        if (config.preferFemaleCharacters && hasMale && !hasFemale &&
            matchedCharacters.none(::isProbablyFemale)
        ) return rejected("场景主体偏向男性")

        val visualHits = visualHints.count(clean::contains)
        val characterBonus = matchedCharacters.size.coerceAtMost(3) * 35
        val femaleBonus = if (hasFemale) 45 else 0
        val dialoguePenalty = when {
            dialogueRatio > 0.85 -> 90
            dialogueRatio > 0.65 -> 45
            else -> 0
        }
        val score = (clean.length.coerceAtMost(240) * 0.35).toInt() +
            visualHits * 24 + characterBonus + femaleBonus - dialoguePenalty

        if (visualHits == 0 && matchedCharacters.isEmpty()) return rejected("缺少可视化描写")
        return NovelSceneCandidate(
            paragraphIndex = -1,
            text = clean,
            matchedCharacters = matchedCharacters,
            score = score
        )
    }

    /**
     * Selects the strongest non-repeated paragraph in a configurable window around the reader.
     * The default behavior does not force a female-only scene.
     */
    fun selectBestScene(
        paragraphs: List<String>,
        currentParagraphIndex: Int,
        characters: List<NovelCharacterProfile>,
        bookId: String,
        excludedIndices: Set<Int> = emptySet(),
        recentTexts: List<String> = emptyList(),
        windowRadius: Int = 10,
        config: NovelSceneSelectionConfig = NovelSceneSelectionConfig()
    ): NovelSceneCandidate? {
        if (paragraphs.isEmpty()) return null
        val start = (currentParagraphIndex - windowRadius).coerceAtLeast(0)
        val end = (currentParagraphIndex + windowRadius).coerceAtMost(paragraphs.lastIndex)

        return (start..end)
            .asSequence()
            .filterNot(excludedIndices::contains)
            .mapNotNull { index ->
                val clean = cleanNovelText(paragraphs[index])
                if (clean.isBlank()) return@mapNotNull null
                val matched = matchCharacters(clean, characters, bookId)
                val scored = scoreParagraph(clean, matched, config)
                if (!scored.eligible) return@mapNotNull null
                if (recentTexts.any { computeTextSimilarity(clean, it) >= config.recentSimilarityThreshold }) {
                    return@mapNotNull null
                }
                val context = buildString {
                    if (index > 0) append(cleanNovelText(paragraphs[index - 1]))
                    if (index > 0 && index < paragraphs.lastIndex) append('\n')
                    if (index < paragraphs.lastIndex) append(cleanNovelText(paragraphs[index + 1]))
                }.take(config.maximumContextCharacters)
                scored.copy(paragraphIndex = index, context = context)
            }
            .maxByOrNull { it.score }
    }

    fun computeTextSimilarity(first: String, second: String): Double {
        val a = normalizeForSimilarity(first)
        val b = normalizeForSimilarity(second)
        if (a.length < 4 || b.length < 4) return 0.0
        val aPairs = a.windowed(2).toSet()
        val bPairs = b.windowed(2).toSet()
        val union = (aPairs + bPairs).size
        if (union == 0) return 0.0
        return aPairs.intersect(bPairs).size.toDouble() / union
    }

    private fun normalizeForSimilarity(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    private fun isProbablyFemale(character: NovelCharacterProfile): Boolean {
        val metadata = "${character.name} ${character.gender} ${character.appearance} ${character.note}"
        return femaleHints.any(metadata::contains)
    }
}
