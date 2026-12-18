package kr.smartdialer.core.ports

data class ContactAccount(val name: String?, val type: String?, val dataSet: String?, val contactCount: Int) {
    val key: String get() = listOf(name, type, dataSet).joinToString("") { if (it == null) "-1:" else "${it.length}:$it" }
    val label: String get() = name?.takeIf { it.isNotBlank() } ?: "기기 연락처"
    val provider: String get() = when (type) {
        "com.google" -> "Google"
        "com.osp.app.signin" -> "Samsung"
        "com.microsoft.exchange", "com.android.exchange" -> "Exchange"
        null, "" -> "기기 저장소"
        else -> if (type.contains("telegram", ignoreCase = true)) "Telegram" else type
    } + (dataSet?.let { " · $it" } ?: "")
}

data class ContactDirectory(val contacts: List<ContactSearchRow>, val accounts: List<ContactAccount>)
