package kr.smartdialer.core

import kr.smartdialer.core.ai.NanoInputBudget
import kotlin.test.*
import org.junit.Test

class NanoInputBudgetTest {
    @Test fun fallbackIncludesUtf8BytesAndRequestMargin() {
        assertEquals(131, NanoInputBudget.estimatedTokens("가"))
        assertEquals(132, NanoInputBudget.estimatedTokens("😀"))
    }
    @Test fun onlyTheObservedTokenizationFailureUsesFallback() {
        assertTrue(NanoInputBudget.tokenizationFailure(10003, "AICore: Tokenization failed."))
        assertFalse(NanoInputBudget.tokenizationFailure(10003, "Other engine failure"))
        assertFalse(NanoInputBudget.tokenizationFailure(1, "Tokenization failed"))
    }
}
