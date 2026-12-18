package kr.smartdialer.core

import kr.smartdialer.core.recording.RecordingFileRules as Rules
import org.junit.Assert.*
import org.junit.Test

class RecordingFileRulesTest {
    @Test fun supportsMinuteParenthesizedAndServiceNumberFilenames() {
        val cases = mapOf(
            "+821012345678-2607061021.mp3" to "01012345678",
            "01012345678-2605111001.mp3" to "01012345678",
            "010-1234-5678(01012345678)_20250313130315.mp3" to "01012345678",
            "20260802_0920+821012345678.ogg" to "01012345678",
            "20260801_0935+82114.ogg" to "114",
            "+8215881234 2025-06-10 11-31-18.m4a" to "15881234"
        )
        cases.forEach { (filename, number) ->
            val result = Rules.detect(filename, Rules.presets())
            assertTrue(filename, result.confirmed)
            assertEquals(filename, number, result.parsed.number)
        }
        val minute = Rules.detect("01012345678-2605111001.mp3", Rules.presets())
        val full = Rules.detect("01012345678_20260511_100100.mp3", Rules.presets())
        assertEquals(full.parsed.timeMs, minute.parsed.timeMs)
        assertTrue(minute.reason.contains("초 미기재"))
    }
    @Test fun nameOnlyFilenamesRetainLabelsForCurrentContactLookup() {
        val cases = mapOf("김민수(회사) 2025-04-04 16-14-41.m4a" to "김민수(회사)",
            "홍길동-가족-2602251041.mp3" to "홍길동-가족",
            "이영희-업무-2603131612 (1).mp3" to "이영희-업무")
        cases.forEach { (filename, label) ->
            val result = Rules.detect(filename, Rules.presets())
            assertFalse(result.confirmed)
            assertNull(result.parsed.number)
            assertNotNull(result.parsed.timeMs)
            assertEquals(label, result.contactLabel)
        }
    }
    @Test fun invalidMinuteTimestampsDoNotBecomeConfirmed() {
        listOf("01012345678-2602301001.mp3", "01012345678-2605112501.mp3",
            "20260801_0965+82114.ogg").forEach {
            val result = Rules.detect(it, Rules.presets())
            assertFalse(it, result.confirmed)
            assertNull(result.parsed.timeMs)
        }
    }
    @Test fun mixedFilenameFormatsResolveToTheSameMetadata() {
        val files = listOf("김민수_01012345678_20261130_143025.m4a", "01012345678_261130_143025.mp3", "20261130_143025_01012345678.wav", "2026-11-30 14-30-25_01012345678.wav", "01012345678_20261130143025.m4a", "김민수_010-1234-5678_2026-11-30_14:30:25.m4a", "2026-11-30 14-30-25_+82-10-1234-5678.wav")
        val results = files.map { Rules.detect(it, Rules.presets()) }
        assertTrue(results.all { it.confirmed })
        assertEquals(1, results.map { it.parsed }.distinct().size)
        assertTrue(results.all { it.rules.isNotEmpty() })
    }
    @Test fun conflictingRulesLeaveFileInRootRegardlessOfOrder() {
        val first = Rules.Rule("first", "첫 번째 번호", "(?<number>0[0-9]{10})_[0-9]+_(?<date>[0-9]{8})_(?<time>[0-9]{6})\\.wav")
        val second = Rules.Rule("second", "두 번째 번호", "[0-9]+_(?<number>0[0-9]{10})_(?<date>[0-9]{8})_(?<time>[0-9]{6})\\.wav")
        val name = "01012345678_01087654321_20261130_143025.wav"
        listOf(listOf(first, second), listOf(second, first)).forEach {
            val result = Rules.detect(name, it)
            assertFalse(result.confirmed)
            assertEquals(2, result.rules.size)
            assertNull(Rules.plan(name, result.parsed.number, result.parsed.timeMs, emptyList()).folder)
        }
        assertTrue(Rules.detect(name, listOf(first, second.copy(enabled = false))).confirmed)
    }
    @Test fun equivalentRulesAreAcceptedButInvalidOrIncompleteMatchesAreNot() {
        val rule = Rules.presets().first()
        val name = "01012345678_20261130_143025.m4a"
        val same = Rules.detect(name, listOf(rule, rule.copy(id = "alias", name = "동일 결과")))
        assertTrue(same.confirmed)
        assertEquals(2, same.rules.size)
        assertFalse(Rules.detect(name, listOf(rule.copy(pattern = "["))).confirmed)
        assertFalse(Rules.detect(name, emptyList()).confirmed)
        assertFalse(Rules.detect("김민수_261130_143025.mp3", Rules.presets()).confirmed)
        assertFalse(Rules.detect("01012345678_20260230_143025.wav", Rules.presets()).confirmed)
    }
    @Test fun parsesFilenameWithoutUsingModificationTime() {
        val parsed = Rules.parse("김민수_01012345678_20261130_143025.m4a", Rules.DEFAULT_PATTERN)
        assertEquals("01012345678", parsed.number)
        assertNotNull(parsed.timeMs)
        assertNull(Rules.parse("녹음.m4a", Rules.DEFAULT_PATTERN).timeMs)
        assertNull(Rules.parse("01012345678_20260230_143025.m4a", Rules.DEFAULT_PATTERN).timeMs)
    }
    @Test fun onlyConfirmedUnregisteredNumberGoesToEtc() {
        assertEquals("ETC", Rules.plan("a.m4a", "01012345678", 1L, emptyList()).folder)
        assertNull(Rules.plan("a.m4a", "01012345678", 1L, null).folder)
        assertNull(Rules.plan("a.m4a", "01012345678", 1L, listOf("가", "나")).folder)
        assertNull(Rules.plan("a.m4a", "01012345678", null, emptyList()).folder)
    }
    @Test fun reviewFilesKeepOriginalNameAndContactFoldersStayDistinct() {
        assertEquals("원본 이름.mp3", Rules.plan("원본 이름.mp3", null, null, null).filename)
        val name = "가".repeat(150) + "/../"
        val a = Rules.plan("a.mp3", "01012345678", 1L, listOf(name))
        val b = Rules.plan("a.mp3", "01087654321", 1L, listOf(name))
        assertNotEquals(a.folder, b.folder)
        assertFalse(a.folder!!.contains('/'))
        assertTrue(a.folder!!.endsWith("01012345678"))
        assertTrue(a.filename.endsWith(".mp3"))
    }
    @Test fun supportsCustomPatternAndCountryCode() {
        val parsed = Rules.parse("+821012345678-20261130-143025.wav", Rules.DEFAULT_PATTERN)
        assertEquals("01012345678", parsed.number)
        assertNotNull(parsed.timeMs)
        val custom = "(?<date>[0-9]{8})_(?<time>[0-9]{6})_(?<number>0[0-9]{10})\\.wav"
        assertEquals("01012345678", Rules.parse("20261130_143025_01012345678.wav", custom).number)
    }
}
