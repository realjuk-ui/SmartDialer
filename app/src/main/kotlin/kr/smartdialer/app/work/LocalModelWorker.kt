package kr.smartdialer.app.work
import android.content.Context
import androidx.work.*
import kr.smartdialer.app.DialerApplication
class LocalModelWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result {
        val graph=(applicationContext as DialerApplication).graph
        val models=when(inputData.getString("model")) { "clova"->graph.clovaModels; "exaone"->graph.exaoneModels; else->return Result.failure() }
        return awaitModelDownload { models.snapshot().let { it.ready to it.downloading } }
    }
}
