package kr.smartdialer.app

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kr.smartdialer.core.library.FontFileRules

class CustomFontStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("appearance", 0)
    private val root = File(app.noBackupFilesDir, "custom-fonts").apply { mkdirs() }
    private fun key(slot: String): String { require(slot in setOf("regular", "bold")); return "custom_font_" + slot }
    fun label(slot: String) = prefs.getString(key(slot) + "_name", null) ?: if(slot == "regular") "기본 글꼴" else "별도 굵은 글꼴 없음 · 자동 굵게"
    fun family(slot: String): FontFamily? = runCatching {
        val name = prefs.getString(key(slot), null) ?: return null
        require(name.matches(Regex("[a-f0-9]{64}\\.font")))
        val file = File(root, name); if(!file.isFile) return null
        FontFamily(androidx.compose.ui.text.font.Typeface(Typeface.Builder(file).build()))
    }.getOrNull()
    suspend fun import(slot: String, uri: Uri): String = withContext(Dispatchers.IO) {
        key(slot); require(uri.scheme == "content")
        var name = "사용자 글꼴"
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if(it.moveToFirst()) name = it.getString(0) ?: name }
        val pending = File.createTempFile("font-", ".pending", root)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val header = ByteArray(4); var headerSize = 0; var total = 0L
            requireNotNull(app.contentResolver.openInputStream(uri)).use { input -> pending.outputStream().use { output ->
                val buffer = ByteArray(65536)
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer); if(count < 0) break
                    total += count; require(total <= FontFileRules.MAX_BYTES) { "글꼴 파일은 20 MB 이하로 선택하세요" }
                    for(i in 0 until minOf(count, 4 - headerSize)) header[headerSize++] = buffer[i]
                    digest.update(buffer, 0, count); output.write(buffer, 0, count)
                }
                output.fd.sync()
            } }
            require(FontFileRules.supportedHeader(header.copyOf(headerSize))) { "유효한 TTF 또는 OTF 파일을 선택하세요" }
            requireNotNull(Typeface.Builder(pending).build()) { "손상되었거나 지원하지 않는 글꼴입니다. 이전 글꼴을 유지합니다" }
            val target = File(root, digest.digest().joinToString("") { "%02x".format(it) } + ".font")
            check(target.isFile || pending.renameTo(target)) { "글꼴 저장 실패" }
            check(prefs.edit().putString(key(slot), target.name).putString(key(slot) + "_name", name)
                .putLong("custom_font_revision", prefs.getLong("custom_font_revision", 0) + 1).commit())
            cleanup(); name
        } finally { pending.delete() }
    }
    fun reset(slot: String) {
        prefs.edit().remove(key(slot)).remove(key(slot) + "_name").putLong("custom_font_revision", prefs.getLong("custom_font_revision", 0) + 1).apply()
        cleanup()
    }
    private fun cleanup() {
        val keep = listOfNotNull(prefs.getString(key("regular"), null), prefs.getString(key("bold"), null)).toSet()
        root.listFiles()?.filter { it.name.endsWith(".font") && it.name !in keep }?.forEach { it.delete() }
    }
}

data class AppFonts(val regular: FontFamily? = null, val bold: FontFamily? = null) {
    fun family(weight: FontWeight) = if(weight.weight >= 600) bold ?: regular else regular
}
val LocalAppFonts = staticCompositionLocalOf { AppFonts() }
@Composable fun rememberAppFonts(): AppFonts {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", 0) }
    val store = remember(context) { CustomFontStore(context) }
    var revision by remember { mutableLongStateOf(prefs.getLong("custom_font_revision", 0)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if(key == "custom_font_revision") revision = prefs.getLong(key, 0) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(revision) { AppFonts(store.family("regular"), store.family("bold")) }
}
