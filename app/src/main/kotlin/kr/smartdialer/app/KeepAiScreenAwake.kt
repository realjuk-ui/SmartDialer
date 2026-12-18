package kr.smartdialer.app

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*

@Composable
fun KeepAiScreenAwake(graph: AppGraph) {
    val activity = LocalActivity.current
    val processing by graph.aiProcessingState.collectAsState()
    DisposableEffect(activity, processing) {
        if (processing) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (processing) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
