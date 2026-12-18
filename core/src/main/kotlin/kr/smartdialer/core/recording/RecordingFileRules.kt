package kr.smartdialer.core.recording

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

object RecordingFileRules {
    const val DEFAULT_PATTERN = ".*?(?<number>0[0-9]{8,10}|\\+82[0-9]{9,10})[_ -]+(?<date>20[0-9]{6})[_ -]?(?<time>[0-9]{6}).*"
    const val DEFAULT_NAME = "{name}_{number}_{datetime}"
    data class Parsed(val number: String?, val timeMs: Long?)
    data class Rule(val id: String, val name: String, val pattern: String, val shortYear: Boolean = false, val enabled: Boolean = true)
    data class Detection(val parsed: Parsed, val rules: List<String>, val reason: String, val contactLabel: String? = null) {
        val confirmed get() = parsed.number != null && parsed.timeMs != null
    }
    fun presets(): List<Rule> {
        val phoneBody = "(?:0[0-9]{1,2}[- ]?[0-9]{3,4}[- ]?[0-9]{4}|\\+82[- ]?(?:[0-9][- ]?){2,10}[0-9]|1[0-9]{2,3}|1[0-9]{3}[- ]?[0-9]{4})"
        val phone = "(?<![0-9])(?<number>$phoneBody)(?![0-9])"
        val tail = "(?: \\([0-9]+\\))?\\.[a-zA-Z0-9]+"
        return listOf(
            Rule("number-date", "번호 + 8자리 날짜", ".*?$phone[_ -]+(?<date>20[0-9]{2}[-.]?[0-9]{2}[-.]?[0-9]{2})[_ -]?(?<time>[0-9]{2}[-.:]?[0-9]{2}[-.:]?[0-9]{2})(?![0-9]).*"),
            Rule("short-date", "번호 + 6자리 날짜 (2000~2099)", ".*?$phone[_ -]+(?<date>[0-9]{6})[_ -]?(?<time>[0-9]{6})(?![0-9]).*", true),
            Rule("date-first", "날짜 + 시간 + 번호", "(?<date>20[0-9]{6})[_ -]?(?<time>[0-9]{6})[_ -]+$phone.*"),
            Rule("separated-date", "구분자 있는 날짜 + 시간 + 번호", "(?<date>20[0-9]{2}[-.][0-9]{2}[-.][0-9]{2})[ _]+(?<time>[0-9]{2}[-.:][0-9]{2}[-.:][0-9]{2})[_ -]+$phone.*"),
            Rule("number-minute", "번호 + 6자리 날짜·분 단위 시간", ".*?$phone[-_ ]+(?<date>[0-9]{6})(?<time>[0-9]{4})$tail", true),
            Rule("parenthesized-number", "괄호 안 번호 + 날짜·시간", ".*?\\((?<number>$phoneBody)\\)[_ -]+(?<date>20[0-9]{6})(?<time>[0-9]{6})$tail"),
            Rule("date-minute-number", "날짜·분 단위 시간 + 번호", "(?<date>20[0-9]{6})[_ -](?<time>[0-9]{4})(?<number>$phoneBody)$tail"),
            Rule("number-separated-date", "번호 + 구분자 날짜·시간", "$phone[ _]+(?<date>20[0-9]{2}[-.][0-9]{2}[-.][0-9]{2})[ _]+(?<time>[0-9]{2}[-.:][0-9]{2}[-.:][0-9]{2})$tail"),
            Rule("contact-date", "연락처 이름 + 날짜·시간", "(?<contact>.+?)[ _]+(?<date>20[0-9]{2}[-.]?[0-9]{2}[-.]?[0-9]{2})[ _](?<time>[0-9]{2}[-.:]?[0-9]{2}[-.:]?[0-9]{2})$tail"),
            Rule("contact-minute", "연락처 이름 + 6자리 날짜·분 단위 시간", "(?<contact>.+)-(?<date>[0-9]{6})(?<time>[0-9]{4})$tail", true)
        )
    }
    fun validate(rule: Rule) {
        require(rule.name.isNotBlank() && rule.pattern.length in 1..1000)
        require(listOf("date", "time").all { rule.pattern.contains("(?<$it>") })
        require(rule.pattern.contains("(?<number>") || rule.pattern.contains("(?<contact>"))
        Regex(rule.pattern)
    }
    fun detect(filename: String, rules: List<Rule>): Detection {
        data class Match(val rule: Rule, val parsed: Parsed, val label: String?, val minutes: Boolean)
        val matches = mutableListOf<Match>()
        try {
            rules.filter { it.enabled }.forEach { rule ->
                validate(rule)
                val match = Regex(rule.pattern).matchEntire(filename)
                if (match != null) {
                    val label = runCatching { match.groups["contact"]?.value?.trim()?.takeIf(String::isNotBlank) }.getOrNull()
                    val clock = runCatching { match.groups["time"]?.value }.getOrNull().orEmpty()
                    matches += Match(rule, parse(filename, rule.pattern, rule.shortYear), label, clock.filter(Char::isDigit).length == 4)
                }
            }
        } catch (_: Exception) { return Detection(Parsed(null, null), emptyList(), "규칙 오류 · 확인 필요") }
        // An explicit phone number takes priority over interpreting that same text as a name.
        val explicit = matches.filter { it.rule.pattern.contains("(?<number>") }
        val chosen = explicit.ifEmpty { matches }
        val names = chosen.map { it.rule.name }
        if(chosen.isEmpty()) return Detection(Parsed(null, null), names, "일치하는 규칙 없음 · 확인 필요")
        if(chosen.any { it.parsed.timeMs == null || (if(explicit.isNotEmpty()) it.parsed.number == null else it.label == null) })
            return Detection(Parsed(null, null), names, "일치 규칙의 번호/이름/일시 불완전 · 확인 필요")
        val values = chosen.map { it.parsed to if(explicit.isEmpty()) it.label else null }.distinct()
        return if(values.size == 1) Detection(values.single().first, names,
            (if(explicit.isEmpty()) "주소록 이름 확인 필요" else "자동 판별") + " · ${names.joinToString()}" +
                if(chosen.any { it.minutes }) " · 분 단위 파일명(초 미기재)" else "", values.single().second)
        else Detection(Parsed(null, null), names, "규칙별 해석 결과 충돌 · 확인 필요")
    }
    data class Plan(val folder: String?, val filename: String, val reason: String)
    fun clean(text: String): String = text.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(100).ifBlank { "미확인" }
    fun parse(filename: String, pattern: String, shortYear: Boolean = false): Parsed {
        val match = Regex(pattern).matchEntire(filename) ?: return Parsed(null, null)
        fun group(name: String) = runCatching { match.groups[name]?.value }.getOrNull()
        val number = group("number")?.let(::normalizeNumber)
        val time = runCatching {
            val date = group("date")?.replace(Regex("[-.]"), "") ?: error("Missing date")
            val clock = group("time")?.replace(Regex("[-.:]"), "") ?: error("Missing time")
            require(date.length == if(shortYear) 6 else 8)
            require(clock.length == 4 || clock.length == 6)
            LocalDateTime.parse((if(shortYear) "20" else "") + date + clock + if(clock.length == 4) "00" else "", DateTimeFormatter.ofPattern("uuuuMMddHHmmss").withResolverStyle(ResolverStyle.STRICT))
                .atZone(ZoneId.of("Asia/Seoul")).toInstant().toEpochMilli()
        }.getOrNull()
        return Parsed(number, time)
    }
    fun normalizeNumber(raw: String): String? {
        val value = raw.replace(Regex("[\\s()\\-.]"), "")
        val number = if(value.startsWith("+82")) {
            val national = value.drop(3).removePrefix("0")
            if(national.startsWith("1") && national.length in listOf(3, 4, 8)) national else "0$national"
        } else value
        return number.takeIf { it.matches(Regex("(?:0[0-9]{8,10}|1[0-9]{2,3}|1[0-9]{7})")) }
    }
    fun plan(original: String, number: String?, timeMs: Long?, contactNames: List<String>?, template: String = DEFAULT_NAME): Plan {
        if(number == null || timeMs == null || contactNames == null || contactNames.size > 1)
            return Plan(null, original, "확인 필요 · 번호/일시/연락처를 확정할 수 없음")
        val name = contactNames.singleOrNull()?.takeIf { it.isNotBlank() }
        val stamp = DateTimeFormatter.ofPattern("uuuuMMdd_HHmmss").withZone(ZoneId.of("Asia/Seoul")).format(java.time.Instant.ofEpochMilli(timeMs))
        val extension = original.substringAfterLast('.', "m4a").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "m4a"
        val base = template.replace("{name}", name?.let(::clean)?.take(48) ?: "미등록").replace("{number}", number).replace("{datetime}", stamp)
        return Plan(if(name == null) "ETC" else clean(name).take(65) + "_" + number, clean(base) + "." + extension,
            if(name == null) "미등록 번호 · ETC" else "등록 연락처 · $name")
    }
}
