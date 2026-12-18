package kr.smartdialer.core.recording

object RecordingBatch {
    val sizes = listOf(100, 300, 1000)
    fun completed(result: String?) = result?.let { it.startsWith("완료") || it.startsWith("중복") } == true
    fun next(selected: Set<Int>, results: Map<Int, String>, size: Int, retry: Boolean = false): List<Int> {
        require(size in sizes)
        return selected.asSequence().sorted().filter {
            if (retry) results.containsKey(it) && !completed(results[it]) else !results.containsKey(it)
        }.take(size).toList()
    }
}
