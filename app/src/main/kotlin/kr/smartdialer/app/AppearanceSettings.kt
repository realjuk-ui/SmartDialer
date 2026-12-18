package kr.smartdialer.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

@Composable fun AppearanceSettings() {
    val context=LocalContext.current
    val prefs=remember{context.getSharedPreferences("appearance",0)}
    val fonts=remember{CustomFontStore(context)}
    val scope=rememberCoroutineScope()
    var dark by remember{mutableStateOf(prefs.getBoolean("dark_mode",false))}
    var slot by remember{mutableStateOf("regular")}
    var revision by remember{mutableIntStateOf(0)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch{
        busy=true
        try{message="적용됨: "+fonts.import(slot,uri);revision++}
        catch(e:CancellationException){throw e}
        catch(e:Exception){message=e.message ?: "글꼴을 읽을 수 없습니다. 이전 글꼴을 유지합니다"}
        finally{busy=false}
    }}
    SettingsSection("화면 모드") { SettingsToggleRow("다크모드",if(dark)"어두운 화면" else "일반 모드",dark){dark=it;prefs.edit().putBoolean("dark_mode",it).apply()} }
    SettingsSection("커스텀 글꼴") {
        SettingsNote("TTF·OTF, 최대 20 MB. 선택한 파일을 앱에 복사하여 공통 적용합니다. 한글이 없는 글자는 기본 글꼴로 보완될 수 있습니다.")
        key(revision){Text("보통: "+fonts.label("regular"));Text("굵게: "+fonts.label("bold"))}
        Button(enabled=!busy,onClick={slot="regular";picker.launch(arrayOf("*/*"))}){Text("보통 글꼴 파일 선택")}
        OutlinedButton(enabled=!busy,onClick={slot="bold";picker.launch(arrayOf("*/*"))}){Text("굵은 글꼴 파일 선택 · 선택 사항")}
        SettingsNote("굵은 글꼴 파일이 없으면 자동 굵게를 사용합니다. 글꼴에 따라 표현이 달라질 수 있습니다.")
        TextButton(enabled=!busy,onClick={fonts.reset("regular");fonts.reset("bold");revision++}){Text("기본 글꼴로 복원")}
        if(busy)LinearProgressIndicator()
        if(message.isNotBlank())Text(message)
    }
    TextSizeSettings()
    SettingsSection("홈 화면") {
        SettingsLinkRow("contact","주소록 바로가기 추가","주소록 아이콘으로 연락처 탭 바로 열기") { message=ContactsShortcut.request(context) }
    }
}
