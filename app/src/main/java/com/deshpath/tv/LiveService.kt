package com.deshpath.tv

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** লাইভ চলার সময় অ্যাপকে ব্যাকগ্রাউন্ডে চালু রাখে। */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("live", "Live", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "live")
        } else Notification.Builder(this)
        val n = builder.setContentTitle("দেশ পথ TV লাইভ").setSmallIcon(R.drawable.icon).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        return START_NOT_STICKY
    }
}
