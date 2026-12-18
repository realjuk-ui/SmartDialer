package kr.smartdialer.core

import kr.smartdialer.core.recording.RecordingBatch
import kotlin.test.*
import org.junit.Test

class RecordingBatchTest {
    @Test fun all2505ItemsCanBeProcessedInBatchesWithoutRepeatingCompletedItems() {
        val selected = (0 until 2505).toSet()
        val results = mutableMapOf<Int, String>()
        val batches = mutableListOf<Int>()
        while (true) {
            val batch = RecordingBatch.next(selected, results, 1000)
            if (batch.isEmpty()) break
            assertTrue(batch.none(results::containsKey))
            batches += batch.size
            batch.forEach { results[it] = "완료 · 테스트" }
        }
        assertEquals(listOf(1000, 1000, 505), batches)
        assertEquals(selected, results.keys)
    }
    @Test fun failedAndIncompleteMovesAreRetriedSeparatelyFromNewItems() {
        val selected = (0..5).toSet()
        val results = mapOf(0 to "완료 · 저장", 1 to "실패 · 접근 불가", 2 to "등록 완료 · 원본 삭제 불가로 원본도 유지")
        assertEquals(listOf(3, 4, 5), RecordingBatch.next(selected, results, 100))
        assertEquals(listOf(1, 2), RecordingBatch.next(selected, results, 100, true))
        assertFalse(RecordingBatch.completed(results[2]))
    }
    @Test fun uncheckedItemsNeverEnterTheBatchAndInvalidSizesAreRejected() {
        assertEquals(listOf(5, 9), RecordingBatch.next(setOf(9, 5), emptyMap(), 300))
        assertTrue(RecordingBatch.next(emptySet(), emptyMap(), 100).isEmpty())
        assertFailsWith<IllegalArgumentException> { RecordingBatch.next(setOf(1), emptyMap(), 0) }
    }
}
