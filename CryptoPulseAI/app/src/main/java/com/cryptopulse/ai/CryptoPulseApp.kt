package com.cryptopulse.ai

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.cryptopulse.ai.data.Repository
import com.cryptopulse.ai.work.AlertWorker
import java.util.concurrent.TimeUnit

class CryptoPulseApp : Application() {
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = Repository(this)
        val ch = NotificationChannel(AlertWorker.CHANNEL, "تنبيهات التوقعات", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "صعود قوي، خطر هبوط، تغيّر الاتجاه، تقلبات غير طبيعية"
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)

        val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("alerts", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
