package kr.smartdialer.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

data class AppTextSizes(val contacts: Int = 100, val dial: Int = 100, val search: Int = 100, val history: Int = 100,
    val contactsBold: Boolean = false, val dialBold: Boolean = true, val searchBold: Boolean = true, val historyBold: Boolean = false) {
    val contactScale get() = contacts / 100f
    val dialScale get() = dial / 100f
    val searchScale get() = search / 100f
    val historyScale get() = history / 100f
    val contactWeight get() = if(contactsBold) FontWeight.Bold else FontWeight.Normal
    val dialWeight get() = if(dialBold) FontWeight.Bold else FontWeight.Normal
    val searchWeight get() = if(searchBold) FontWeight.Bold else FontWeight.Normal
    val historyWeight get() = if(historyBold) FontWeight.Bold else FontWeight.Normal
}
val LocalAppTextSizes = staticCompositionLocalOf { AppTextSizes() }
private fun readSizes(p: SharedPreferences) = AppTextSizes(p.getInt("font_contacts",100).coerceIn(80,150),p.getInt("font_dial",100).coerceIn(80,150),p.getInt("font_search",100).coerceIn(80,150),p.getInt("font_history",100).coerceIn(80,150),p.getBoolean("font_contacts_bold",false),p.getBoolean("font_dial_bold",true),p.getBoolean("font_search_bold",true),p.getBoolean("font_history_bold",false))
@Composable fun rememberAppTextSizes(): AppTextSizes {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var sizes by remember(prefs) { mutableStateOf(readSizes(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if(key?.startsWith("font_")==true) sizes=readSizes(prefs) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return sizes
}
@Composable fun TextSizeSettings() {
    val context=LocalContext.current
    val prefs=remember(context){context.getSharedPreferences("appearance",0)}
    val s=LocalAppTextSizes.current
    val fonts=LocalAppFonts.current
    SettingsSection("항목별 글자 크기·굵게") {
        SettingsNote("80~150% · 시스템 글자 크기도 함께 적용됩니다.")
        listOf("contacts" to "연락처", "dial" to "다이얼 숫자", "search" to "초성검색", "history" to "최근 통화 목록").forEach { (key,label) ->
            val percent=when(key){"contacts"->s.contacts;"dial"->s.dial;"search"->s.search;else->s.history}
            val bold=when(key){"contacts"->s.contactsBold;"dial"->s.dialBold;"search"->s.searchBold;else->s.historyBold}
            val weight=if(bold) FontWeight.Bold else FontWeight.Normal
            SettingsToggleRow(label + " · " + percent + "%", "굵게",bold){prefs.edit().putBoolean("font_"+key+"_bold",it).apply()}
            Slider(value=percent.toFloat(),onValueChange={prefs.edit().putInt("font_"+key,it.roundToInt()).apply()},valueRange=80f..150f,steps=13)
            val base=if(key=="dial")27 else 16
            Text(when(key){"dial"->"0123456789";"search"->"ㄱㅁㅅ · 이름으로 검색";"history"->"김민서 · 010-1234-5678 · 14:30";else->"김민서  010-1234-5678"}, fontSize=(base*percent/100f).sp,lineHeight=((base+7)*percent/100f).sp,fontWeight=weight,fontFamily=fonts.family(weight))
        }
        TextButton(onClick={val e=prefs.edit();listOf("contacts","dial","search","history").forEach{e.remove("font_"+it).remove("font_"+it+"_bold")};e.apply()}){Text("크기·굵게 기본값으로")}
    }
}
