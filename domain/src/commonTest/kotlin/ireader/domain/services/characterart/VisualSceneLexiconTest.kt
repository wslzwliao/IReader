package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisualSceneLexiconTest {
    @Test
    fun rewardsMultipleVisualCategoriesAndFemaleSubject() {
        val result = VisualSceneLexiconScorer.score(
            text = "少女穿着白色长裙，银色长发垂落肩头，站在月光下的庭院中。",
            lexicon = VisualSceneLexicon.defaults(),
            requireFemaleSubject = true
        )

        assertTrue(result.eligible)
        assertTrue(result.comboBonus >= 90)
        assertTrue(result.groupHits.any { it.groupId == "femaleSubject" })
        assertTrue(result.groupHits.any { it.groupId == "clothing" })
    }

    @Test
    fun hardBlocksMinorAndCoerciveScenes() {
        val minor = VisualSceneLexiconScorer.score(
            text = "未成年少女穿着白色长裙，银色长发站在月光下。",
            requireFemaleSubject = true
        )
        val coercion = VisualSceneLexiconScorer.score(
            text = "少女被下药后遭到强迫，衣衫凌乱地倒在房间里。",
            requireFemaleSubject = true
        )

        assertFalse(minor.eligible)
        assertFalse(coercion.eligible)
    }

    @Test
    fun supportsDifferentScoringProfiles() {
        val text = "成年女子穿着睡衣，长发披散，脸颊泛红，坐在床边。"
        val sfw = VisualSceneLexiconScorer.score(
            text,
            lexicon = VisualSceneLexicon.defaults(SceneScoringProfile.SFW),
            requireFemaleSubject = true
        )
        val nsfw = VisualSceneLexiconScorer.score(
            text,
            lexicon = VisualSceneLexicon.defaults(SceneScoringProfile.NSFW),
            requireFemaleSubject = true
        )

        assertTrue(nsfw.score >= sfw.score)
    }
}
