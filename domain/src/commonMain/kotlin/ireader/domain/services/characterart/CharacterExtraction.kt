package ireader.domain.services.characterart

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

data class ExtractedCharacterDraft(
    val name: String,
    val aliases: List<String>,
    val appearance: String,
    val note: String = "",
    val gender: String = "",
    val personality: String = "",
    val history: String = "",
    val status: String = "",
    val matchedExistingId: String? = null
)

object CharacterExtraction {
    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    fun buildSystemPrompt(naturalLanguageMode: Boolean): String {
        val appearanceFormat = if (naturalLanguageMode) {
            "使用简短英文自然语言描述外貌、发型发色、瞳色、年龄感和常见服饰。"
        } else {
            "使用英文 Danbooru 标签，逗号分隔，例如 1girl, silver hair, blue eyes, navy cape。"
        }
        return """
你是小说角色外观档案整理助手。阅读小说正文，提取有明确视觉描写的重要命名角色，忽略一笔带过的路人。
$appearanceFormat
如果角色已存在，保留未变化的固有外貌，只合并正文明确出现的新变化；没有变化的角色不要重复输出。
只返回 JSON 数组，每项格式：
[{"name":"角色全名","aliases":["常见简称"],"appearance":"英文外貌描述","gender":"明确时填写","personality":"正文明确体现的稳定性格","history":"正文明确交代的经历","status":"本段结束时的状态","note":"简短中文说明"}]
所有信息必须有正文依据，不得推测。没有足够依据的字段省略。
        """.trimIndent()
    }

    fun buildUserPrompt(
        text: String,
        existingCharacters: List<NovelCharacterProfile>
    ): String {
        val existing = existingCharacters.joinToString("\n") {
            "- ${it.name}（别名：${it.aliases.joinToString("、")}）：${it.appearance}"
        }.ifBlank { "（当前暂无已录入角色）" }
        return """
【已有角色档案】
$existing

【需要扫描的小说正文】
${text.take(12000)}
        """.trimIndent()
    }

    fun parse(
        raw: String,
        existingCharacters: List<NovelCharacterProfile>
    ): Result<List<ExtractedCharacterDraft>> {
        var candidate = raw.trim()
            .replace(Regex("<thinking>[\\s\\S]*?</thinking>", RegexOption.IGNORE_CASE), "")
            .trim()
        val fence = Regex("```(?:json)?\\s*([\\s\\S]*?)\\s*```", RegexOption.IGNORE_CASE)
            .find(candidate)?.groupValues?.getOrNull(1)
        candidate = PromptResponseRecovery.recover(if (fence != null) fence.trim() else candidate)
        val start = candidate.indexOf('[')
        val end = candidate.lastIndexOf(']')
        if (start < 0 || end <= start) {
            return Result.failure(IllegalArgumentException("模型未返回有效的角色 JSON 数组"))
        }
        val rows = runCatching {
            json.parseToJsonElement(candidate.substring(start, end + 1)) as JsonArray
        }.getOrElse {
            return Result.failure(IllegalArgumentException("解析角色档案失败：${it.message}"))
        }

        val drafts = rows.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            fun value(key: String): String =
                (row[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val name = value("name")
            val appearance = value("appearance").ifBlank { value("appearanceTags") }
            if (name.isBlank() || appearance.isBlank()) return@mapNotNull null
            val aliases = (row["aliases"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                .filter(String::isNotBlank)
                .distinct()
            val matched = existingCharacters.firstOrNull { old ->
                val oldNames = (listOf(old.name) + old.aliases).map { it.trim().lowercase() }
                val newNames = (listOf(name) + aliases).map { it.trim().lowercase() }
                newNames.any(oldNames::contains)
            }
            ExtractedCharacterDraft(
                name = name,
                aliases = aliases.filterNot { it.equals(name, ignoreCase = true) },
                appearance = appearance,
                note = value("note"),
                gender = value("gender"),
                personality = value("personality"),
                history = value("history"),
                status = value("status"),
                matchedExistingId = matched?.id
            )
        }
        return Result.success(drafts)
    }

    fun merge(
        existing: List<NovelCharacterProfile>,
        drafts: List<ExtractedCharacterDraft>,
        bookId: String
    ): List<NovelCharacterProfile> {
        val result = existing.toMutableList()
        drafts.forEach { draft ->
            val index = result.indexOfFirst { current ->
                current.bookId == bookId && (
                    current.id == draft.matchedExistingId ||
                    current.name.equals(draft.name, ignoreCase = true) ||
                    current.aliases.any { it.equals(draft.name, ignoreCase = true) } ||
                    draft.aliases.any { alias ->
                        alias.equals(current.name, ignoreCase = true) ||
                            current.aliases.any { it.equals(alias, ignoreCase = true) }
                    }
                )
            }
            if (index >= 0) {
                val old = result[index]
                result[index] = old.copy(
                    aliases = (old.aliases + draft.aliases).distinct(),
                    appearance = draft.appearance.ifBlank { old.appearance },
                    gender = draft.gender.ifBlank { old.gender },
                    personality = draft.personality.ifBlank { old.personality },
                    history = draft.history.ifBlank { old.history },
                    status = draft.status.ifBlank { old.status },
                    note = draft.note.ifBlank { old.note }
                )
            } else {
                val id = "character-$bookId-${result.size + 1}"
                result += NovelCharacterProfile(
                    id = id,
                    bookId = bookId,
                    name = draft.name,
                    aliases = draft.aliases,
                    appearance = draft.appearance,
                    gender = draft.gender,
                    personality = draft.personality,
                    history = draft.history,
                    status = draft.status,
                    note = draft.note
                )
            }
        }
        return result
    }
}
