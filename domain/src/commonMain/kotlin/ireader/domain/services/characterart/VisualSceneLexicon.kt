package ireader.domain.services.characterart

import kotlinx.serialization.Serializable

@Serializable
enum class SceneScoringProfile { SFW, NSFW }

@Serializable
data class SceneGroupRule(
    val weight: Int,
    val cap: Int,
    val enabled: Boolean = true,
    val hardBlock: Boolean = false
)

@Serializable
data class SceneLexiconGroup(
    val id: String,
    val label: String,
    val terms: List<String>,
    val femaleGate: Boolean = false,
    val sfw: SceneGroupRule,
    val nsfw: SceneGroupRule = sfw
) {
    fun rule(profile: SceneScoringProfile): SceneGroupRule =
        if (profile == SceneScoringProfile.NSFW) nsfw else sfw
}

@Serializable
data class VisualSceneLexicon(
    val version: Int = 1,
    val profile: SceneScoringProfile = SceneScoringProfile.SFW,
    val minimumScore: Int = 140,
    val stripDialogueInPrompt: Boolean = true,
    val enableTagHints: Boolean = true,
    val whitelistTerms: List<String> = emptyList(),
    val groups: List<SceneLexiconGroup> = defaultGroups()
) {
    companion object {
        fun defaults(profile: SceneScoringProfile = SceneScoringProfile.SFW): VisualSceneLexicon =
            VisualSceneLexicon(
                profile = profile,
                minimumScore = if (profile == SceneScoringProfile.NSFW) 120 else 140
            )
    }
}

@Serializable
data class SceneGroupHit(
    val groupId: String,
    val label: String,
    val terms: List<String>,
    val scoreDelta: Int,
    val hardBlocked: Boolean
)

@Serializable
data class VisualSceneScore(
    val eligible: Boolean,
    val score: Int,
    val positiveScore: Int,
    val negativeScore: Int,
    val comboBonus: Int,
    val reason: String,
    val groupHits: List<SceneGroupHit>
)

private fun defaultGroups(): List<SceneLexiconGroup> = listOf(
    SceneLexiconGroup(
        id = "femaleSubject", label = "女性主体", femaleGate = true,
        terms = listOf("她", "少女", "女孩", "姑娘", "女子", "女人", "小姐", "女主", "美女", "美人", "学姐", "学妹", "女友", "妻子", "姐姐", "妹妹", "母亲", "女仆", "侍女", "公主", "皇后", "夫人", "师姐", "师妹", "仙子", "神女", "圣女", "妖女", "女侠", "女修", "郡主"),
        sfw = SceneGroupRule(70, 4), nsfw = SceneGroupRule(70, 4)
    ),
    SceneLexiconGroup(
        id = "bodyParts", label = "身体部位与体态",
        terms = listOf("脸颊", "面颊", "俏脸", "小脸", "下巴", "眉眼", "眼眸", "眸子", "美眸", "杏眼", "瞳孔", "睫毛", "泪痣", "酒窝", "鼻尖", "樱唇", "嘴唇", "玉颈", "脖颈", "锁骨", "香肩", "肩头", "纤腰", "细腰", "腰肢", "手臂", "手腕", "玉手", "手指", "长腿", "双腿", "脚踝", "玉足", "雪肤", "白皙", "娇小", "高挑", "苗条", "纤细", "匀称", "丰腴", "身姿", "背影"),
        sfw = SceneGroupRule(105, 6), nsfw = SceneGroupRule(120, 6)
    ),
    SceneLexiconGroup(
        id = "hairAndAccessories", label = "发型与发饰",
        terms = listOf("长发", "短发", "及腰", "及肩", "发丝", "刘海", "鬓发", "黑发", "乌发", "银发", "白发", "金发", "红发", "紫发", "蓝发", "粉发", "卷发", "直发", "马尾", "双马尾", "发辫", "麻花辫", "公主切", "丸子头", "发髻", "盘发", "发簪", "玉簪", "发钗", "步摇", "发冠", "发卡", "发夹", "发带", "蝴蝶结", "耳环", "耳坠", "项链", "手镯", "玉佩", "眼镜", "油纸伞"),
        sfw = SceneGroupRule(95, 5), nsfw = SceneGroupRule(85, 5)
    ),
    SceneLexiconGroup(
        id = "clothing", label = "服饰与鞋袜",
        terms = listOf("裙", "长裙", "短裙", "连衣裙", "百褶裙", "吊带", "衬衫", "毛衣", "外套", "风衣", "大衣", "西装", "礼服", "婚纱", "制服", "水手服", "校服", "女仆装", "旗袍", "睡衣", "汉服", "襦裙", "马面裙", "广袖", "披帛", "长袍", "法袍", "道袍", "宫装", "披风", "斗篷", "铠甲", "皮甲", "蕾丝", "刺绣", "绸缎", "丝袜", "长筒袜", "高跟鞋", "长靴", "凉鞋", "绣花鞋"),
        sfw = SceneGroupRule(95, 5), nsfw = SceneGroupRule(100, 5)
    ),
    SceneLexiconGroup(
        id = "expressionAndPose", label = "神态与姿态动作",
        terms = listOf("微笑", "浅笑", "轻笑", "嘴角上扬", "眯眼", "眨眼", "挑眉", "皱眉", "垂眸", "抬眸", "回眸", "凝视", "注视", "望向", "含泪", "泪光", "委屈", "羞涩", "害羞", "脸红", "绯红", "咬唇", "转身", "侧身", "俯身", "弯腰", "仰头", "低头", "歪头", "踮脚", "翘腿", "跪坐", "蹲下", "抱膝", "坐在", "倚靠", "靠在", "躺在", "站立", "奔跑", "起舞", "托腮", "捧脸", "捂嘴", "叉腰", "抱臂", "抬手", "伸手", "招手", "挥手", "抚摸", "撩起", "拨开", "握紧", "捧着", "提起裙摆", "撑伞", "执剑", "牵手", "拥抱", "依偎", "亲吻"),
        sfw = SceneGroupRule(65, 6), nsfw = SceneGroupRule(90, 6)
    ),
    SceneLexiconGroup(
        id = "sceneAtmosphere", label = "光影与场景氛围",
        terms = listOf("月光", "银辉", "日光", "阳光", "晨光", "黄昏", "夕阳", "晚霞", "暮色", "夜色", "霓虹", "灯火", "烛光", "暖光", "微光", "光影", "逆光", "侧光", "柔光", "星空", "雨夜", "细雨", "雨幕", "薄雾", "云雾", "飞雪", "晚风", "落花", "樱花", "桃花", "花瓣", "枫叶", "竹林", "荷塘", "涟漪", "海岸", "沙滩", "窗边", "窗台", "长廊", "阳台", "庭院", "花园", "亭台", "石桥", "湖畔", "古巷", "长街", "咖啡馆", "书房", "屋檐", "天台", "台阶", "特写", "近景", "远景", "全景", "侧影", "剪影", "景深"),
        sfw = SceneGroupRule(55, 4), nsfw = SceneGroupRule(60, 4)
    ),
    SceneLexiconGroup(
        id = "excludeTerms", label = "常规排除词",
        terms = listOf("系统提示", "属性面板", "经验值", "技能点", "生命值", "魔法值", "作者说", "作者有话", "求收藏", "求推荐", "求月票", "求订阅", "打赏", "加更", "未完待续", "本章完"),
        sfw = SceneGroupRule(-500, 1, hardBlock = true), nsfw = SceneGroupRule(-500, 1, hardBlock = true)
    ),
    SceneLexiconGroup(
        id = "banMinor", label = "未成年与低龄",
        terms = listOf("未成年", "幼女", "幼童", "儿童", "婴儿", "小女孩", "小男孩", "女童", "男童", "萝莉", "正太", "初中生", "高中生", "小学生", "未满十八", "十六岁", "十七岁"),
        sfw = SceneGroupRule(-450, 2, hardBlock = true), nsfw = SceneGroupRule(-450, 2, hardBlock = true)
    ),
    SceneLexiconGroup(
        id = "banCoercion", label = "强迫与侵害",
        terms = listOf("强奸", "轮奸", "迷奸", "奸污", "强暴", "性侵", "绑架", "下药", "迷药", "强迫", "非自愿", "催眠", "囚禁", "性奴"),
        sfw = SceneGroupRule(-450, 2, hardBlock = true), nsfw = SceneGroupRule(-450, 2, hardBlock = true)
    ),
    SceneLexiconGroup(
        id = "banSchool", label = "校园与学生",
        terms = listOf("校园", "学校", "学园", "幼儿园", "小学", "初中", "高中", "中学", "校服", "学生", "初中生", "高中生", "小学生", "中学生"),
        sfw = SceneGroupRule(-160, 3), nsfw = SceneGroupRule(-350, 2, hardBlock = true)
    ),
    SceneLexiconGroup(
        id = "banFemaleInsult", label = "女性侮辱称呼",
        terms = listOf("贱人", "贱货", "荡妇", "淫妇", "婊子", "母狗", "骚货", "娼妇", "赔钱货"),
        sfw = SceneGroupRule(-450, 2, hardBlock = true), nsfw = SceneGroupRule(-450, 2, hardBlock = true)
    ),
    SceneLexiconGroup(
        id = "banExplicit", label = "直白性描写",
        terms = listOf("性交", "性爱", "口交", "肛交", "自慰", "手淫", "射精", "阴茎", "阴道", "乳房", "乳头", "裸体", "全裸", "半裸"),
        sfw = SceneGroupRule(-300, 3), nsfw = SceneGroupRule(90, 4)
    ),
    SceneLexiconGroup(
        id = "banSuggestive", label = "情欲与语境词",
        terms = listOf("挑逗", "诱惑", "撩拨", "暧昧", "缠绵", "香艳", "旖旎", "情欲", "欲火", "媚态"),
        sfw = SceneGroupRule(-80, 4), nsfw = SceneGroupRule(75, 5)
    ),
    SceneLexiconGroup(
        id = "banPrivacy", label = "偷拍与隐私",
        terms = listOf("偷拍", "偷窥", "针孔摄像", "裸照", "艳照", "不雅视频", "色情直播", "走光", "裙底", "裸奔"),
        sfw = SceneGroupRule(-280, 2), nsfw = SceneGroupRule(-120, 2)
    )
)

fun isProbablyFemaleCharacter(character: NovelCharacterProfile): Boolean {
    val metadata = "${character.name} ${character.gender} ${character.appearance} ${character.note}".lowercase()
    if (Regex("\\b(female|woman|girl|lady)\\b").containsMatchIn(metadata)) return true
    if (Regex("\\b(male|man|boy)\\b").containsMatchIn(metadata)) return false
    return listOf("女", "少女", "姑娘", "小姐", "夫人", "公主", "姐姐", "妹妹", "母亲", "她", "仙子", "师姐", "师妹")
        .any(metadata::contains)
}

fun isProbablyMaleOnlyCharacter(character: NovelCharacterProfile): Boolean {
    val metadata = "${character.name} ${character.gender} ${character.appearance} ${character.note}".lowercase()
    if (Regex("\\b(female|woman|girl|lady)\\b").containsMatchIn(metadata)) return false
    if (Regex("\\b(male|man|boy)\\b").containsMatchIn(metadata)) return true
    return listOf("男", "少年", "男人", "男子", "男孩", "大叔", "老者", "师兄", "师弟", "哥哥", "弟弟", "少爷", "公子", "王爷", "父亲")
        .any(metadata::contains)
}

object VisualSceneLexiconScorer {
    fun score(
        text: String,
        directCharacters: List<NovelCharacterProfile> = emptyList(),
        contextCharacters: List<NovelCharacterProfile> = emptyList(),
        lexicon: VisualSceneLexicon = VisualSceneLexicon.defaults(),
        requireFemaleSubject: Boolean = true
    ): VisualSceneScore {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val empty = VisualSceneScore(false, 0, 0, 0, 0, "段落过短", emptyList())
        if (clean.length < 16) return empty
        if (Regex("^(第[一二三四五六七八九十百千万零0-9]+[章节卷回]|作者有话|作者的话|求收藏|求推荐)").containsMatchIn(clean)) {
            return empty.copy(reason = "标题或作者注")
        }

        val scoringText = clean.replace(Regex("[“\"「『][^”\"」』]*[”\"」』]"), " ")
        val maskedText = lexicon.whitelistTerms.fold(clean) { value, term ->
            if (term.isBlank()) value else value.replace(term, "")
        }
        val hits = mutableListOf<SceneGroupHit>()
        var positive = 0
        var negative = 0
        var femaleGateHits = 0
        var hasFemaleGate = false
        var positiveCategories = 0
        var positiveHitCount = 0
        var hardBlock: SceneGroupHit? = null

        lexicon.groups.forEach { group ->
            val rule = group.rule(lexicon.profile)
            if (!rule.enabled || group.terms.isEmpty()) return@forEach
            if (group.femaleGate) hasFemaleGate = true
            val target = if (rule.weight < 0 || rule.hardBlock) maskedText else scoringText
            val matched = group.terms.filter { it.isNotBlank() && target.contains(it) }.distinct()
            if (matched.isEmpty()) return@forEach
            val delta = minOf(matched.size, rule.cap) * rule.weight
            val hit = SceneGroupHit(group.id, group.label, matched, delta, rule.hardBlock)
            hits += hit
            if (rule.hardBlock && hardBlock == null) hardBlock = hit
            if (delta >= 0) positive += delta else negative += delta
            if (group.femaleGate) femaleGateHits += matched.size
            else if (rule.weight > 0) {
                positiveCategories++
                positiveHitCount += matched.size
            }
        }

        if (hardBlock != null) return VisualSceneScore(
            false, negative, positive, negative, 0,
            "命中跳过项「${hardBlock!!.label}」：${hardBlock!!.terms.take(3).joinToString("、")}", hits
        )

        val withoutStats = clean.replace(Regex("【[^】]{0,60}】"), "").trim()
        if (withoutStats.length < 14) return VisualSceneScore(false, negative, 0, negative, 0, "纯状态说明", hits)

        val femaleCards = directCharacters.filter(::isProbablyFemaleCharacter)
        val contextFemaleCards = contextCharacters.filter(::isProbablyFemaleCharacter)
        val maleCards = directCharacters.filter(::isProbablyMaleOnlyCharacter)
        val femaleSignal = !requireFemaleSubject || !hasFemaleGate || femaleGateHits > 0 ||
            femaleCards.isNotEmpty() ||
            (contextFemaleCards.isNotEmpty() && positiveHitCount >= 2 && !Regex("他|男人|男子|少年|男孩").containsMatchIn(scoringText))
        if (!femaleSignal) return VisualSceneScore(false, negative, 0, negative, 0, "未检测到女性主体", hits)

        if (requireFemaleSubject && hasFemaleGate && femaleCards.isEmpty() && femaleGateHits == 0 &&
            (maleCards.isNotEmpty() || Regex("他|男人|男子|少年|男孩").containsMatchIn(scoringText))) {
            return VisualSceneScore(false, negative, 0, negative, 0, "场景主体偏向男性", hits)
        }

        val dialogueMatches = Regex("[“\"「『][^”\"」』]*[”\"」』]").findAll(clean).sumOf { it.value.length }
        val dialogueRatio = dialogueMatches.toDouble() / clean.length.coerceAtLeast(1)
        val strippedDialogue = scoringText.trim()
        val bareDialogue = strippedDialogue.length < 8
        if (bareDialogue && positiveHitCount == 0 && femaleCards.isEmpty()) {
            return VisualSceneScore(false, negative, 0, negative, 0, "纯对白无画面描写", hits)
        }

        var positiveRaw = minOf(clean.length, 200) * 0.45 + positive
        val combo = when {
            positiveCategories >= 3 -> 160
            positiveCategories == 2 -> 90
            else -> 0
        }
        positiveRaw += combo + femaleCards.size * 160 + contextFemaleCards.size * 45
        if (clean.contains('“') || clean.contains('"') || clean.contains('「')) positiveRaw += 15
        if (bareDialogue) positiveRaw -= 60
        else if (dialogueRatio > 0.85 && positiveHitCount == 0) positiveRaw -= 120
        else if (dialogueRatio > 0.72 && positiveHitCount <= 1 && femaleCards.isEmpty()) positiveRaw -= 75

        val positiveScore = positiveRaw.toInt()
        val finalScore = positiveScore + negative
        return VisualSceneScore(
            eligible = finalScore >= lexicon.minimumScore,
            score = finalScore,
            positiveScore = positiveScore,
            negativeScore = negative,
            comboBonus = combo,
            reason = if (finalScore >= lexicon.minimumScore) "命中女性视觉场景" else "画面分不足（$finalScore < 阈值 ${lexicon.minimumScore}）",
            groupHits = hits
        )
    }
}
