package com.wgclient.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * 连接期间常驻的通知栏速度显示。
 * 用 TrafficStats 统计本应用 uid 的收发字节，每秒取差值算速率。
 */
class SpeedService : Service() {

    companion object {
        private const val CHANNEL_ID = "wgclient_speed"
        private const val NOTIF_ID = 2001

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, SpeedService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, SpeedService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastRx = 0L
    private var lastTx = 0L
    private var lastTime = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!VpnController.connected.value) {
                stopSelf()
                return
            }
            val now = SystemClock.elapsedRealtime()
            val rx = TrafficStats.getUidRxBytes(Process.myUid()).coerceAtLeast(0)
            val tx = TrafficStats.getUidTxBytes(Process.myUid()).coerceAtLeast(0)
            if (lastTime > 0L) {
                val dt = (now - lastTime).coerceAtLeast(1) / 1000.0
                val down = ((rx - lastRx).coerceAtLeast(0) / dt).toLong()
                val up = ((tx - lastTx).coerceAtLeast(0) / dt).toLong()
                updateNotification(up, down)
            }
            lastRx = rx
            lastTx = tx
            lastTime = now
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, buildNotification("正在测速…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(tick)
        lastTime = 0L
        handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun format(bytesPerSec: Long): String = when {
        bytesPerSec >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB/s", bytesPerSec / 1048576.0)
        bytesPerSec >= 1024L -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
        else -> "$bytesPerSec B/s"
    }

    private fun updateNotification(up: Long, down: Long) {
        val text = "↑ ${format(up)}   ↓ ${format(down)}"
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildNotification(text))
        } catch (_: Throwable) {
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "连接速度", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                ch.description = "连接后显示上传与下载速度"
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_speed)
            .setContentTitle(getString(R.string.notif_connected, getString(R.string.app_name)))
            .setContentText(text)
            .setTicker(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
