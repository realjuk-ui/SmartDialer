package kr.smartdialer.core.ai

/** Strip protocol markers only; never invent missing summary content. */
object LocalSummaryOutput {
    private val heads get() = SummaryFormatting.headings(SummaryPrompts.CONVERSATION_FORMAT)
    fun visible(raw: String): String? {
        var text = raw.trim()
        if(text.startsWith("<think>",true)) {
            val end = text.indexOf("</think>",ignoreCase=true)
            if(end<0) return null
            text=text.substring(end+8).trimStart()
        }
        while(text.startsWith("</think>",true)) text=text.substring(8).trimStart()
        text=SummaryFormatting.clean(text)
        if(text.contains("<think",true) || text.contains("</think",true) || text.contains("<|")) return null
        if(text.startsWith("{") || text.startsWith("[") && Regex("^\\[\\s*(?:\\{|\"|\\[)").containsMatchIn(text)) return null
        if(Regex("\\{\\s*\"[^\"]+\"\\s*:").containsMatchIn(text) || text.contains("```")) return null
        return text.takeIf { it.isNotBlank() && it.length<=50000 }
    }
    fun formatted(raw: String): String? = visible(raw)?.lines()?.joinToString("\n") { line ->
        val plain=line.trim().trim('*').trim().replace(Regex("^#{1,6}\\s*"),"").trimEnd(':').trim()
        heads.firstOrNull { it==plain || it.removeSurrounding("[","]")==plain } ?: line
    }?.trim()?.takeIf { SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,it) }

    fun section(raw: String,index: Int): String? {
        require(index in heads.indices)
        val text=visible(raw) ?: return null
        val lines=text.lines()
        val start=lines.indexOfFirst { it.trim().trim('*').trim()==heads[index] }
        val body=if(start>=0) lines.drop(start+1).takeWhile { it.trim().trim('*').trim() !in heads }.joinToString("\n").trim()
            else if(lines.any { it.trim().trim('*').trim() in heads }) return null else text
        return body.takeIf { it.length<=10000 && it.trim('-', '•',' ').isNotBlank() }
    }
    fun assemble(bodies: List<String>): String {
        require(bodies.size==heads.size)
        return heads.mapIndexed { i,h -> h+"\n"+requireNotNull(section(bodies[i],i)) }.joinToString("\n\n")
            .also { require(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,it)) }
    }
    fun reason(code: String?): String = when(code) {
        "LOCAL_AI_MODEL_LOAD_FAILED" -> "모델 로딩 실패 · 파일 상태와 여유 메모리를 확인하세요"
        "MODEL_CHAT_TEMPLATE_MISSING", "LOCAL_AI_TEMPLATE_FAILED" -> "모델 대화 형식을 적용하지 못했습니다 · 앱 업데이트를 확인하세요"
        "LOCAL_AI_CONTEXT_FAILED", "LOCAL_SUMMARY_MEMORY" -> "실행 메모리 부족 · 다른 앱을 닫고 재테스트하세요"
        "LOCAL_AI_INPUT_TOO_LONG" -> "모델 입력 한도 초과 · 원본은 유지됩니다"
        "LOCAL_AI_OUTPUT_TRUNCATED" -> "모델 출력이 길이 제한으로 중단됐습니다 · 다시 테스트하세요"
        "LOCAL_SUMMARY_FORMAT" -> "요약 항목을 완성하지 못했습니다 · 원본과 이전 결과는 유지됩니다"
        "LOCAL_AI_DECODE_FAILED", "LOCAL_AI_TOKENIZE_FAILED" -> "모델 추론 처리 실패 · 다시 테스트하세요"
        else -> "로컬 모델 실행 실패 · 모델 준비 상태를 확인하고 재테스트하세요"
    }
}
