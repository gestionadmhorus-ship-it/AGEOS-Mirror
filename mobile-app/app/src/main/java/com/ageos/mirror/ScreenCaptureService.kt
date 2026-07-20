package com.ageos.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class ScreenCaptureService : Service() {

    companion object {
        private var webRTCManager: WebRTCManager? = null
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(1, createNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val data = intent?.getParcelableExtra<Intent>("data")
        val serverUrl = intent?.getStringExtra("serverUrl") ?: "http://192.168.100.2:3001"
        val roomId = intent?.getStringExtra("roomId") ?: "default"
        
        if (data != null) {
            webRTCManager = WebRTCManager(applicationContext, serverUrl, roomId)
            webRTCManager?.onStateChange = { state ->
                updateNotification(state)
            }
            webRTCManager?.startScreenCapture(data)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        webRTCManager?.stopCapture()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun updateNotification(state: String) {
        val notification = createNotification(state)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(1, notification)
    }

    private fun createNotification(state: String = "Iniciando Transmisión..."): Notification {
        val channelId = "ScreenCaptureChannel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "AGEO Mirror Transmisión",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("AGEO Mirror Transmisor")
            .setContentText(state)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
    }
}
