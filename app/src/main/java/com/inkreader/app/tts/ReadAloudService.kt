package com.inkreader.app.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.inkreader.app.MainActivity
import com.inkreader.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 朗读前台服务：保证后台继续播放，并在通知栏提供播放控制。
 *
 * 通过 [start] / [stop] 静态辅助函数启停；Activity 不绑定，只发广播与观察状态。
 */
class ReadAloudService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager by lazy { ReadAloudManager.get(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(ReadAloudState()))
        scope.launch {
            manager.state.collectLatest { state ->
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(state))
                if (!state.playing && !state.paused) {
                    // 播放结束，停止服务（延迟一点让通知更新可见）
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> manager.togglePlayPause()
            ACTION_NEXT -> manager.next()
            ACTION_PREV -> manager.prev()
            ACTION_STOP -> {
                manager.stop()
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "语音朗读", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "后台朗读控制" }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: ReadAloudState): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or immutFlag()
        )

        val toggleIcon = if (state.playing) android.R.drawable.ic_media_pause
        else android.R.drawable.ic_media_play
        val toggleAction = action(ACTION_TOGGLE, if (state.playing) "暂停" else "继续", toggleIcon)
        val prevAction = action(ACTION_PREV, "上一段", android.R.drawable.ic_media_previous)
        val nextAction = action(ACTION_NEXT, "下一段", android.R.drawable.ic_media_next)
        val stopAction = action(ACTION_STOP, "停止", android.R.drawable.ic_menu_close_clear_cancel)

        val content = if (state.totalSegments > 0) {
            "第 ${state.currentSegment + 1}/${state.totalSegments} 段 · ${state.title}"
        } else {
            "语音朗读"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("墨阅 · 语音朗读")
            .setContentText(state.currentText.ifBlank { content }.take(80))
            .setSubText(content)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(state.playing || state.paused)
            .addAction(prevAction)
            .addAction(toggleAction)
            .addAction(nextAction)
            .addAction(stopAction)
            .build()
    }

    private fun action(action: String, label: String, icon: Int): NotificationCompat.Action {
        val pi = PendingIntent.getService(
            this, action.hashCode(),
            Intent(this, ReadAloudService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or immutFlag()
        )
        return NotificationCompat.Action(icon, label, pi)
    }

    private fun immutFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    companion object {
        private const val CHANNEL_ID = "inkreader_tts"
        private const val NOTIFICATION_ID = 2026
        private const val ACTION_TOGGLE = "inkreader.tts.toggle"
        private const val ACTION_NEXT = "inkreader.tts.next"
        private const val ACTION_PREV = "inkreader.tts.prev"
        private const val ACTION_STOP = "inkreader.tts.stop"

        fun start(context: Context) {
            val intent = Intent(context, ReadAloudService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ReadAloudService::class.java))
        }
    }
}
