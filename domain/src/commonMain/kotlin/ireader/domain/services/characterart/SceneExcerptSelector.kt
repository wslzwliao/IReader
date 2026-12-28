package ireader.domain.services.characterart

data class SceneExcerpt(
    val text: String,
    val score: Int
)

/** Sentence-level excerpt selection and compact Chinese-to-English visual tag hints. */
object SceneExcerptSelector {
    private val tagHints = listOf(
        "月光" to "moonlight", "银辉" to "moonlight", "银色长发" to "silver hair", "黑色长发" to "long black hair", "夕阳" to "sunset", "黄昏" to "sunset, dusk",
        "晚霞" to "sunset glow", "晨光" to "morning light", "阳光" to "sunlight", "夜色" to "night",
        "霓虹" to "neon lights", "烛光" to "candlelight", "暖光" to "warm lighting", "逆光" to "backlighting",
        "星空" to "starry sky", "雨夜" to "rain, night", "细雨" to "light rain", "飞雪" to "snowing",
        "薄雾" to "mist", "樱花" to "cherry blossoms", "花瓣" to "falling petals", "竹林" to "bamboo forest",
        "海边" to "beach, ocean", "窗边" to "by window", "长廊" to "hallway", "阳台" to "balcony",
        "庭院" to "courtyard", "花园" to "garden", "石桥" to "stone bridge", "湖畔" to "lakeside",
        "咖啡馆" to "cafe", "书房" to "study room", "天台" to "rooftop", "特写" to "close-up",
        "近景" to "upper body", "远景" to "wide shot", "侧影" to "profile", "剪影" to "silhouette",
        "微笑" to "smile", "浅笑" to "gentle smile", "回眸" to "looking back", "凝视" to "gazing",
        "泪光" to "tears", "脸红" to "blush", "害羞" to "shy, blush", "眨眼" to "wink",
        "托腮" to "hand on chin", "垂眸" to "looking down", "长发" to "long hair", "短发" to "short hair",
        "银发" to "silver hair", "白发" to "white hair", "金发" to "blonde hair", "黑发" to "black hair",
        "双马尾" to "twintails", "高马尾" to "high ponytail", "马尾" to "ponytail", "发簪" to "hairpin",
        "发带" to "hair ribbon", "蝴蝶结" to "bow", "耳坠" to "earrings", "眼镜" to "glasses",
        "汉服" to "hanfu", "襦裙" to "hanfu, skirt", "旗袍" to "qipao", "婚纱" to "wedding dress",
        "礼服" to "evening dress", "女仆装" to "maid outfit", "白裙" to "white dress",
        "红裙" to "red dress", "黑裙" to "black dress", "连衣裙" to "dress", "百褶裙" to "pleated skirt",
        "白衬衫" to "white shirt", "丝袜" to "pantyhose", "高跟鞋" to "high heels", "赤足" to "barefoot",
        "撑伞" to "holding umbrella", "执剑" to "holding sword", "折扇" to "folding fan"
    )

    fun extractTagHints(text: String, maxTags: Int = 12): List<String> {
        if (text.isBlank() || maxTags <= 0) return emptyList()
        val result = linkedSetOf<String>()
        tagHints.forEach { (source, target) ->
            if (text.contains(source)) {
                target.split(',').map(String::trim).filter(String::isNotBlank).forEach(result::add)
            }
            if (result.size >= maxTags) return result.take(maxTags)
        }
        return result.toList()
    }

    fun stripDialogueQuotes(text: String): String {
        val withoutQuotes = text
            .replace(Regex("[“\"「『][^”\"」』]*[”\"」』]"), " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\s*([，。！？；、])\\s*"), "$1")
            .replace(Regex("[，、]{2,}"), "，")
            .trim()
        return if (withoutQuotes.length >= 16) withoutQuotes else text.trim()
    }

    fun selectPassingExcerpt(
        text: String,
        directCharacters: List<NovelCharacterProfile>,
        contextCharacters: List<NovelCharacterProfile> = emptyList(),
        lexicon: VisualSceneLexicon = VisualSceneLexicon.defaults(),
        requireFemaleSubject: Boolean = true,
        stripDialogue: Boolean = true
    ): SceneExcerpt {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val fullScore = VisualSceneLexiconScorer.score(
            clean, directCharacters, contextCharacters, lexicon, requireFemaleSubject
        )
        val sentences = Regex("[^。！？；!?;\\n]+[。！？；!?;]?")
            .findAll(clean).map { it.value.trim() }.filter(String::isNotBlank).toList()
        if (sentences.size <= 1 || !fullScore.eligible) {
            val result = if (stripDialogue) stripDialogueQuotes(clean) else clean
            return SceneExcerpt(result, fullScore.score)
        }

        val femaleNames = directCharacters.filter(::isProbablyFemaleCharacter)
            .flatMap { listOf(it.name) + it.aliases }.filter(String::isNotBlank)
        val femaleTerms = lexicon.groups.filter { it.femaleGate && it.rule(lexicon.profile).enabled }
            .flatMap { it.terms }
        val positiveGroups = lexicon.groups.filter {
            it.rule(lexicon.profile).enabled && it.rule(lexicon.profile).weight > 0
        }
        val anchors = linkedSetOf<Int>()
        sentences.forEachIndexed { index, sentence ->
            if (femaleNames.any(sentence::contains)) anchors += index
        }
        sentences.forEachIndexed { index, sentence ->
            if (sentence.contains("她") || femaleTerms.any(sentence::contains)) anchors += index
        }
        if (anchors.isEmpty()) {
            sentences.forEachIndexed { index, sentence ->
                if (positiveGroups.any { group -> group.terms.any(sentence::contains) }) anchors += index
            }
        }
        if (anchors.isEmpty()) anchors += 0

        fun visualBonus(sentence: String): Int = positiveGroups.sumOf { group ->
            val rule = group.rule(lexicon.profile)
            minOf(group.terms.count(sentence::contains), rule.cap) * rule.weight
        }

        var best: SceneExcerpt? = null
        anchors.forEach { anchor ->
            var left = anchor
            var right = anchor
            while (true) {
                val span = sentences.subList(left, right + 1).joinToString("").trim()
                val score = VisualSceneLexiconScorer.score(
                    span, directCharacters, contextCharacters, lexicon, requireFemaleSubject
                )
                if (score.eligible) {
                    val candidate = SceneExcerpt(
                        if (stripDialogue) stripDialogueQuotes(span) else span,
                        score.score
                    )
                    if (best == null || candidate.text.length < best!!.text.length) best = candidate
                    break
                }
                val canLeft = left > 0
                val canRight = right < sentences.lastIndex
                if (!canLeft && !canRight) break
                if (canLeft && !canRight) left--
                else if (!canLeft && canRight) right++
                else if (visualBonus(sentences[left - 1]) > visualBonus(sentences[right + 1])) left--
                else right++
            }
            if (best != null && best!!.text.length <= 140) return best!!
        }
        val selected = best ?: SceneExcerpt(clean, fullScore.score)
        return if (stripDialogue) selected.copy(text = stripDialogueQuotes(selected.text)) else selected
    }
}
