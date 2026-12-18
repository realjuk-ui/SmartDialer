package kr.smartdialer.core

import kotlin.test.*
import kr.smartdialer.core.library.FontFileRules

class FontFileRulesTest {
    @Test fun recognizesSfntTrueTypeAndOpenTypeHeaders(){assertTrue(FontFileRules.supportedHeader(byteArrayOf(0,1,0,0)));assertTrue(FontFileRules.supportedHeader("OTTOfont".toByteArray()))}
    @Test fun rejectsEmptyShortAndUnrelatedFiles(){assertFalse(FontFileRules.supportedHeader(byteArrayOf()));assertFalse(FontFileRules.supportedHeader(byteArrayOf(0,1)));assertFalse(FontFileRules.supportedHeader("PKXX".toByteArray()));assertFalse(FontFileRules.supportedHeader("{\"font\":1}".toByteArray()))}
}
