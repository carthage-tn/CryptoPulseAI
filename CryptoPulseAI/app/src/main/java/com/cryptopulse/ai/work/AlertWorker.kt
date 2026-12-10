package com.cryptopulse.ai.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cryptopulse.ai.CryptoPulseApp
import com.cryptopulse.ai.MainActivity
import com.cryptopulse.ai.R
import com.cryptopulse.ai.data.AlertLog
import com.cryptopulse.ai.engine.Predictor

/**
 * Runs about every 15 minutes (Android may delay it to save battery):
 * scores due forecasts, re-runs the model for watched coins, sends alerts.
 */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        const val CHANNEL = "alerts"
        private const val QUIET_MS = 3 * 60 * 60 * 1000L     // same alert at most every 3 hours
    }

    override suspend fun doWork(): Result {
        val repo = (applicationContext as CryptoPulseApp).repo
        val s = repo.settings
        runCatching { repo.resolvePending() }
        if (repo.model() == null) return Result.success()
        for (coin in s.watched) {
            val res = runCatching { repo.forecast(coin) }.getOrNull() ?: continue
            val f = res.forecasts?.firstOrNull { it.hours == s.alertHours } ?: continue
            val pct = Predictor.percents(f.pDown, f.pSide, f.pUp)
            val thr = s.threshold.toDouble()
            val hTxt = hoursText(f.hours)
            if (s.alertUp && f.pUp >= thr) notify(coin, "up", "$coin: احتمال صعود قوي ${pct[2]}%", "خلال $hTxt · السعر الآن ${fmt(f.priceNow)}")
            if (s.alertDown && f.pDown >= thr) notify(coin, "down", "$coin: خطر هبوط ${pct[0]}%", "خلال $hTxt · السعر الآن ${fmt(f.priceNow)}")
            val last = s.lastClass(coin)
            val now = f.predictedClass
            if (s.alertTrend && last != -1 && now != 1 && last != 1 && now != last) {
                notify(coin, "trend", "$coin: تغيّر الاتجاه", "التوقع أصبح ${if (now == 2) "صاعداً" else "هابطاً"} خلال $hTxt")
            }
            if (now != 1) s.setLastClass(coin, now)
            if (s.alertVolatility && res.signals?.volatilityAlert == true) {
                notify(coin, "vol", "$coin: تقلبات غير طبيعية", "حركة أو حجم تداول أكبر بكثير من المعتاد في الساعة الأخيرة")
            }
        }
        return Result.success()
    }

    private fun hoursText(h: Int) = if (h < 24) "$h ساعة" else "${h / 24} يوم"
    private fun fmt(x: Double) = com.cryptopulse.ai.ui.Fmt.price(x)

    private fun notify(coin: String, type: String, title: String, text: String) {
        val repo = (applicationContext as CryptoPulseApp).repo
        val now = System.currentTimeMillis()
        if (now - repo.settings.lastAlert(coin, type) < QUIET_MS) return
        repo.settings.setLastAlert(coin, type, now)
        repo.db.logAlert(AlertLog(now, coin, type, "$title — $text"))
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val intent = Intent(applicationContext, MainActivity::class.java).putExtra("coin", coin)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(applicationContext, (coin + type).hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\nتوقع إحصائي وليس نصيحة مالية."))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify((coin + type).hashCode(), n)
    }
}
