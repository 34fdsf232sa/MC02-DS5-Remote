package com.mc02.balance.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Foreground dataSync service that keeps unlimited full-sensor CSV disk streaming alive
 * while the app is backgrounded or the screen is locked.
 */
class RecordingForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val result = runCatching {
            ensureChannel()
            val notification = buildNotification(sessionId)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        if (result.isFailure) {
            // Missing POST_NOTIFICATIONS or foreground restrictions must never crash or abort recording.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "MC02 传感器录制",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "保持全传感器 CSV 后台持续直写磁盘"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(sessionId: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("MC02 全传感器 CSV 录制中")
            .setContentText("无上限直写磁盘 · 切后台持续记录")
            .setSmallIcon(android.R.drawable.ic_menu_save)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (sessionId.isNotBlank()) {
            builder.setSubText(sessionId)
        }
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "mc02_recording"
        private const val NOTIFICATION_ID = 0x4D43
        private const val EXTRA_SESSION_ID = "session_id"
        private const val ACTION_STOP = "com.mc02.balance.recording.ACTION_STOP"

        fun start(context: Context, sessionId: String) {
            runCatching {
                val appContext = context.applicationContext
                val intent = Intent(appContext, RecordingForegroundService::class.java)
                    .putExtra(EXTRA_SESSION_ID, sessionId)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                appContext.stopService(Intent(appContext, RecordingForegroundService::class.java))
            }
        }
    }
}
