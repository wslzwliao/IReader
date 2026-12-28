package ireader.domain.services.characterart

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class CharacterPromptCaption(
    val name: String = "",
    val caption: String,
    val negative: String = ""
)

data class ScenePromptResult(
    val positivePrompt: String,
    val negativePrompt: String = "",
    val aspect: String? = null,
    val characterCaptions: List<CharacterPromptCaption> = emptyList(),
    val rawResponse: String = ""
)

/** Parses yuedu-compatible JSON and plain-text prompt responses. */
object LlmPromptOutputParser {
    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun parse(raw: String): Result<ScenePromptResult> {
        var text = raw.trim()
        if (text.isBlank()) return Result.failure(IllegalArgumentException("模型没有返回提示词"))

        text = text.replace(Regex("<thinking>[\\s\\S]*?</thinking>", RegexOption.IGNORE_CASE), "").trim()
        val openThinking = text.indexOf("<thinking>", ignoreCase = true)
        if (openThinking >= 0) text = text.substring(0, openThinking).trim()
        val fenced = Regex("```(?:json)?\\s*([\\s\\S]*?)\\s*```", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)
        val candidate = PromptResponseRecovery.recover(fenced?.trim() ?: text)

        val objectStart = candidate.indexOf('{')
        val objectEnd = candidate.lastIndexOf('}')
        if (objectStart >= 0 && objectEnd > objectStart) {
            val parsed = runCatching {
                json.parseToJsonElement(candidate.substring(objectStart, objectEnd + 1)).jsonObject
            }.getOrNull()
            if (parsed != null) {
                val positive = parsed.string("positive", "positive_prompt", "prompt", "tag")
                val negative = parsed.string("negative", "negative_prompt")
                val aspect = parsed.string("aspect").lowercase().takeIf {
                    it in setOf("portrait", "landscape", "square")
                }
                val captions = parsed["charCaptions"] ?: parsed["char_captions"]
                val characterCaptions = runCatching {
                    captions?.jsonArray?.mapNotNull { item ->
                        val row = item.jsonObject
                        val caption = row.string("caption", "tag", "prompt")
                        caption.takeIf(String::isNotBlank)?.let {
                            CharacterPromptCaption(
                                name = row.string("name"),
                                caption = it,
                                negative = row.string("negative", "uc")
                            )
                        }
                    }?.take(6).orEmpty()
                }.getOrDefault(emptyList())
                if (positive.isNotBlank()) {
                    val invalid = detectInvalidPrompt(positive)
                    if (invalid != null) return Result.failure(IllegalArgumentException(invalid))
                    return Result.success(
                        ScenePromptResult(positive, negative, aspect, characterCaptions, raw)
                    )
                }
                return Result.failure(IllegalArgumentException("模型返回了 JSON，但 positive 字段为空"))
            }
        }

        val plain = candidate.trim().removeSurrounding("```").trim()
        val invalid = detectInvalidPrompt(plain)
        if (invalid != null) return Result.failure(IllegalArgumentException(invalid))
        if (plain.isBlank() || plain == "{}") {
            return Result.failure(IllegalArgumentException("模型没有返回有效绘图提示词"))
        }
        return Result.success(ScenePromptResult(positivePrompt = plain, rawResponse = raw))
    }

    private fun JsonObject.string(vararg keys: String): String {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.contentOrNull?.trim()?.takeIf(String::isNotEmpty)?.let { return it }
        }
        return ""
    }

    private fun detectInvalidPrompt(value: String): String? {
        val text = value.trim()
        val refusal = listOf(
            Regex("我无法(根据|按照|基于|为您|为你|处理|生成|提供|完成)"),
            Regex("(抱歉|对不起|很遗憾)[，,\\s]*(我)?无法"),
            Regex("\\b(i cannot|i can't|i am unable to|i'm unable to)\\b.{0,80}\\b(generate|create|provide|assist)\\b", RegexOption.IGNORE_CASE)
        )
        return if (refusal.any { it.containsMatchIn(text) }) {
            "模型拒绝生成提示词，已跳过本次生图"
        } else null
    }
}
