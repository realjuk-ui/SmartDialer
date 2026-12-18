package kr.smartdialer.app

import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.net.Uri

object ContactsShortcut {
    const val ID="smartdialer_contacts"
    private fun info(context:Context)=ShortcutInfo.Builder(context,ID).setShortLabel("주소록").setLongLabel("Smart Dialer 주소록")
        .setIcon(Icon.createWithResource(context,R.drawable.ic_contacts_shortcut))
        .setIntent(Intent(context,MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("smartdialer://contacts")).putExtra("tab",2).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)).build()
    fun matches(intent:Intent)=intent.data?.scheme=="smartdialer" && intent.data?.host=="contacts"
    fun publish(context:Context){runCatching{
        val manager=context.getSystemService(ShortcutManager::class.java)
        if(manager.dynamicShortcuts.none{it.id==ID})manager.addDynamicShortcuts(listOf(info(context)))
    }}
    fun request(context:Context):String=try {
        val manager=context.getSystemService(ShortcutManager::class.java)
        if(!manager.isRequestPinShortcutSupported) "홈 화면에서 앱 아이콘을 길게 눌러 주소록을 끌어다 놓으세요"
        else if(manager.pinnedShortcuts.any{it.id==ID && it.isEnabled}) "주소록 바로가기가 이미 추가되어 있습니다"
        else if(manager.requestPinShortcut(info(context),null)) "홈 화면 추가 확인에서 추가를 눌러주세요" else "런처에서 바로가기 추가를 지원하지 않습니다"
    }catch(_:Exception){"홈 화면 추가를 요청하지 못했습니다. 잠금 해제 후 다시 시도하세요"}
}
