package kr.smartdialer.core.ai

/** Conservative text-only fallback when AICore's token-count endpoint is broken. */
object NanoInputBudget {
    fun estimatedTokens(prompt: String): Int = prompt.toByteArray(Charsets.UTF_8).size + 128
    fun tokenizationFailure(code: Int, message: String?) = code == 10003 && message?.contains("Tokenization failed", ignoreCase = true) == true
}
