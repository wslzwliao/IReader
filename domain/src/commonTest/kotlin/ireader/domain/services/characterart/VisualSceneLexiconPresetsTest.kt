package ireader.domain.services.characterart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisualSceneLexiconPresetsTest {
    @Test
    fun appliesGenrePresetWithoutWeakeningNsfwSafetyBlocks() {
        val defaults = VisualSceneLexicon.defaults(SceneScoringProfile.NSFW)
        val result = VisualSceneLexiconPresets.apply(defaults, "xianxia")

        assertEquals(130, result.minimumScore)
        assertEquals(110, result.groups.first { it.id == "clothing" }.nsfw.weight)
        assertTrue(result.groups.first { it.id == "banMinor" }.nsfw.hardBlock)
        assertTrue(result.groups.first { it.id == "banCoercion" }.nsfw.hardBlock)
    }

    @Test
    fun editsAreImmutableAndClampThreshold() {
        val defaults = VisualSceneLexicon.defaults()
        val result = VisualSceneLexiconEditor.setMinimumScore(defaults, 5000)
        val changed = VisualSceneLexiconEditor.updateGroup(result, "clothing") {
            it.copy(weight = 9999, cap = 99)
        }

        assertEquals(1000, changed.minimumScore)
        assertEquals(500, changed.groups.first { it.id == "clothing" }.sfw.weight)
        assertEquals(10, changed.groups.first { it.id == "clothing" }.sfw.cap)
        assertFalse(defaults === changed)
    }
}
