package ireader.domain.services.characterart

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CharacterArtSettingsSerializationTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun roundTripsVisualLexiconAndPromptPresets() {
        val lexicon = VisualSceneLexicon.defaults()
        val lexiconRoundTrip = json.decodeFromString<VisualSceneLexicon>(json.encodeToString(lexicon))
        assertEquals(lexicon.minimumScore, lexiconRoundTrip.minimumScore)
        assertEquals(lexicon.groups.map { it.id }, lexiconRoundTrip.groups.map { it.id })

        val library = PromptPresetLibrary.defaults()
        val libraryRoundTrip = json.decodeFromString<PromptPresetLibrary>(json.encodeToString(library))
        assertEquals(library.activePresetId, libraryRoundTrip.activePresetId)
        assertEquals(library.presets.map { it.name }, libraryRoundTrip.presets.map { it.name })
        assertTrue(libraryRoundTrip.activePreset() != null)
    }

    @Test
    fun roundTripsCharacterMemoryStore() {
        val character = NovelCharacterProfile(
            id = "character-1",
            bookId = "book-1",
            name = "林月",
            appearance = "silver hair, blue eyes"
        )
        val store = CharacterMemoryManager.upsert(
            CharacterMemoryStore(),
            bookId = "book-1",
            character = character,
            timestamp = 100L,
            appearance = character.appearance
        )
        val decoded = json.decodeFromString<CharacterMemoryStore>(json.encodeToString(store))
        assertEquals(store, decoded)
    }
}
