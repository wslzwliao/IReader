package ireader.domain.services.characterart

/** Recovers common truncated JSON responses without changing valid responses. */
object PromptResponseRecovery {
    fun stripKnownTrailingBlocks(input: String): String {
        val patterns = listOf(
            Regex("\\n?\\s*<\\/?(?:tw-postscript|xxs-npc-memo|hallucinated-update-variables)[^>]*>[\\s\\S]*$", RegexOption.IGNORE_CASE),
            Regex("\\n?\\s*\\[\\[(?:START|END)_(?:TW_POSTSCRIPT|NPC_MEMO)\\]\\][\\s\\S]*$", RegexOption.IGNORE_CASE)
        )
        return patterns.fold(input) { text, pattern -> text.replace(pattern, "") }.trimEnd()
    }

    fun closeTruncatedJson(input: String): String {
        val text = input.trim()
        if (text.isEmpty() || (text.first() != '{' && text.first() != '[')) return input
        val stack = mutableListOf<Char>()
        var quoted = false
        var escaped = false
        for (char in text) {
            if (quoted) {
                when {
                    escaped -> escaped = false
                    char == '\\\\' -> escaped = true
                    char == '"' -> quoted = false
                }
                continue
            }
            when (char) {
                '"' -> quoted = true
                '{' -> stack += '}'
                '[' -> stack += ']'
                '}', ']' -> {
                    if (stack.lastOrNull() != char) return input
                    stack.removeAt(stack.lastIndex)
                }
            }
        }
        if (stack.isEmpty() && !quoted) return input
        var candidate = text
        if (quoted) candidate += '"'
        candidate = candidate.replace(Regex(",\\s*$"), "") + stack.asReversed().joinToString("")
        return candidate
    }

    fun recover(input: String): String {
        val stripped = stripKnownTrailingBlocks(input)
        return closeTruncatedJson(stripped)
    }
}
