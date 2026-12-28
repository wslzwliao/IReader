package ireader.domain.services.characterart

data class SceneLexiconGenrePreset(
    val id: String,
    val label: String,
    val description: String,
    val minimumScore: Int,
    val stripDialogueInPrompt: Boolean = true,
    val enableTagHints: Boolean = true,
    val groupOverrides: Map<String, SceneGroupRule>
)

object VisualSceneLexiconPresets {
    val all: List<SceneLexiconGenrePreset> = listOf(
        SceneLexiconGenrePreset(
            id = "balanced",
            label = "均衡默认",
            description = "适合大多数轻小说与网文，兼顾人物细节和场景氛围。",
            minimumScore = 140,
            groupOverrides = mapOf(
                "femaleSubject" to SceneGroupRule(70, 4),
                "bodyParts" to SceneGroupRule(105, 6),
                "hairAndAccessories" to SceneGroupRule(95, 5),
                "clothing" to SceneGroupRule(95, 5),
                "expressionAndPose" to SceneGroupRule(65, 6),
                "sceneAtmosphere" to SceneGroupRule(55, 4)
            )
        ),
        SceneLexiconGenrePreset(
            id = "xianxia",
            label = "古风仙侠",
            description = "提高发饰、衣袂和光影场景的权重。",
            minimumScore = 130,
            groupOverrides = mapOf(
                "femaleSubject" to SceneGroupRule(70, 4),
                "bodyParts" to SceneGroupRule(100, 6),
                "hairAndAccessories" to SceneGroupRule(110, 6),
                "clothing" to SceneGroupRule(110, 6),
                "expressionAndPose" to SceneGroupRule(65, 6),
                "sceneAtmosphere" to SceneGroupRule(80, 5)
            )
        ),
        SceneLexiconGenrePreset(
            id = "urban",
            label = "现代都市",
            description = "突出穿搭与神态，适当提高入选阈值。",
            minimumScore = 150,
            groupOverrides = mapOf(
                "femaleSubject" to SceneGroupRule(70, 4),
                "bodyParts" to SceneGroupRule(105, 6),
                "hairAndAccessories" to SceneGroupRule(90, 5),
                "clothing" to SceneGroupRule(105, 6),
                "expressionAndPose" to SceneGroupRule(70, 6),
                "sceneAtmosphere" to SceneGroupRule(65, 4)
            )
        )
    )

    fun apply(
        lexicon: VisualSceneLexicon,
        presetId: String,
        profile: SceneScoringProfile = lexicon.profile
    ): VisualSceneLexicon {
        val preset = all.firstOrNull { it.id == presetId } ?: return lexicon
        val updated = lexicon.groups.map { group ->
            val override = preset.groupOverrides[group.id] ?: return@map group
            if (profile == SceneScoringProfile.NSFW &&
                group.id in setOf("banSchool", "banMinor", "banCoercion", "banFemaleInsult")
            ) return@map group
            if (profile == SceneScoringProfile.SFW) group.copy(sfw = override)
            else group.copy(nsfw = override)
        }
        return lexicon.copy(
            profile = profile,
            minimumScore = preset.minimumScore,
            stripDialogueInPrompt = preset.stripDialogueInPrompt,
            enableTagHints = preset.enableTagHints,
            groups = updated
        )
    }
}

object VisualSceneLexiconEditor {
    fun updateGroup(
        lexicon: VisualSceneLexicon,
        groupId: String,
        profile: SceneScoringProfile = lexicon.profile,
        transform: (SceneGroupRule) -> SceneGroupRule
    ): VisualSceneLexicon = lexicon.copy(
        groups = lexicon.groups.map { group ->
            if (group.id != groupId) group
            else {
                val updated = transform(group.rule(profile)).let { rule ->
                    rule.copy(
                        weight = rule.weight.coerceIn(-500, 500),
                        cap = rule.cap.coerceIn(1, 10)
                    )
                }
                if (profile == SceneScoringProfile.SFW) group.copy(sfw = updated)
                else group.copy(nsfw = updated)
            }
        }
    )

    fun replaceTerms(
        lexicon: VisualSceneLexicon,
        groupId: String,
        terms: List<String>
    ): VisualSceneLexicon = lexicon.copy(
        groups = lexicon.groups.map { group ->
            if (group.id != groupId) group
            else group.copy(terms = terms.map(String::trim).filter(String::isNotBlank).distinct())
        }
    )

    fun setMinimumScore(lexicon: VisualSceneLexicon, score: Int): VisualSceneLexicon =
        lexicon.copy(minimumScore = score.coerceIn(-500, 1000))

    fun setWhitelist(lexicon: VisualSceneLexicon, terms: List<String>): VisualSceneLexicon =
        lexicon.copy(whitelistTerms = terms.map(String::trim).filter(String::isNotBlank).distinct())

    fun setProfile(lexicon: VisualSceneLexicon, profile: SceneScoringProfile): VisualSceneLexicon =
        lexicon.copy(
            profile = profile,
            minimumScore = if (profile == SceneScoringProfile.NSFW) {
                lexicon.minimumScore.coerceAtMost(120)
            } else {
                lexicon.minimumScore.coerceAtLeast(140)
            }
        )
}
