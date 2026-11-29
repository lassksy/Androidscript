package app.scriptable.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.work.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Notifications: immediate or scheduled via WorkManager. 通知:立即或通过 WorkManager 定时。 */
object Notifier {
    private const val CH = "scripts"

    fun post(ctx: Context, id: String, title: String, sub: String, body: String, url: String?) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Scripts", NotificationManager.IMPORTANCE_DEFAULT))
        val b = android.app.Notification.Builder(ctx, CH).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body).setSubText(sub).setAutoCancel(true)
        if (!url.isNullOrEmpty()) b.setContentIntent(PendingIntent.getActivity(ctx, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
        nm.notify(id.hashCode(), b.build())
    }

    fun schedule(ctx: Context, a: JSONObject) {
        val delaySec = a.optLong("delay", 0)
        val data = workDataOf("id" to a.optString("id"), "t" to a.optString("title"), "s" to a.optString("sub"),
            "b" to a.optString("body"), "u" to a.optString("url"))
        if (delaySec <= 0) { post(ctx, a.optString("id"), a.optString("title"), a.optString("sub"), a.optString("body"), a.optString("url")); return }
        WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<NotifyWorker>().setInputData(data).setInitialDelay(delaySec, TimeUnit.SECONDS).build())
    }
}

class NotifyWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        Notifier.post(applicationContext, inputData.getString("id") ?: "n", inputData.getString("t") ?: "", inputData.getString("s") ?: "",
            inputData.getString("b") ?: "", inputData.getString("u"))
        return Result.success()
    }
}

/** Quick Settings tile that runs the chosen script headlessly. 快捷设置磁贴:后台运行所选脚本。 */
class RunTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun script() = getSharedPreferences("app", 0).getString("tile_script", null)
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; label = script() ?: getString(R.string.app_name); updateTile() } }
    override fun onClick() { val n = script() ?: return; scope.launch { ScriptRunner.run(applicationContext, n, RunEnv(interactive = false)) } }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
