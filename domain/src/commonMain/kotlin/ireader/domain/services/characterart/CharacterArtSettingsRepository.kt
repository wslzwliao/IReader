package ireader.domain.services.characterart

import ireader.domain.preferences.prefs.ReaderPreferences
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface ChapterArtTaskQueueStore {
    fun loadTaskQueue(): ChapterArtTaskQueue
    fun saveTaskQueue(value: ChapterArtTaskQueue)
}

/**
 * Single source of truth for AI illustration settings used by both reader and settings UI.
 * All stored values are versioned JSON strings in the existing cross-platform preference store.
 */
class CharacterArtSettingsRepository(
    private val preferences: ReaderPreferences
) : ChapterArtTaskQueueStore {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun loadVisualSceneLexicon(): VisualSceneLexicon =
        decodeOrDefault(preferences.characterArtVisualLexicon().get()) {
            VisualSceneLexicon.defaults()
        }

    fun saveVisualSceneLexicon(value: VisualSceneLexicon) {
        preferences.characterArtVisualLexicon().set(json.encodeToString(value))
    }

    fun loadPromptPresetLibrary(): PromptPresetLibrary =
        decodeOrDefault(preferences.characterArtPromptPresets().get()) {
            PromptPresetLibrary.defaults()
        }

    fun savePromptPresetLibrary(value: PromptPresetLibrary) {
        preferences.characterArtPromptPresets().set(json.encodeToString(value))
    }

    fun loadCharacterMemory(): CharacterMemoryStore =
        decodeOrDefault(preferences.characterArtMemory().get()) {
            CharacterMemoryStore()
        }

    fun saveCharacterMemory(value: CharacterMemoryStore) {
        preferences.characterArtMemory().set(json.encodeToString(value))
    }

    override fun loadTaskQueue(): ChapterArtTaskQueue =
        decodeOrDefault(preferences.characterArtTaskQueue().get()) {
            ChapterArtTaskQueue()
        }

    override fun saveTaskQueue(value: ChapterArtTaskQueue) {
        preferences.characterArtTaskQueue().set(json.encodeToString(value))
    }

    fun updateCharacterMemory(
        transform: (CharacterMemoryStore) -> CharacterMemoryStore
    ): CharacterMemoryStore {
        val updated = transform(loadCharacterMemory())
        saveCharacterMemory(updated)
        return updated
    }

    private inline fun <reified T> decodeOrDefault(
        raw: String,
        defaultValue: () -> T
    ): T {
        if (raw.isBlank()) return defaultValue()
        return runCatching { json.decodeFromString<T>(raw) }.getOrElse { defaultValue() }
    }
}
