package com.bonbon.photosorter

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

const val EXTRA_DAY = "day"

object Notifier {
    private const val CHANNEL = "daily_pick"

    fun createChannel(ctx: Context) {
        val ch = NotificationChannel(CHANNEL, "오늘의 사진 정리", NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = "매일 무작위로 고른 날짜의 사진을 정리하라고 알려줘요"
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    /** 날짜마다 알림을 하나씩 따로 띄움 */
    @SuppressLint("MissingPermission")
    fun post(ctx: Context, days: List<LocalDate>, remaining: (LocalDate) -> Int) {
        if (!PhotoRepo.canNotify(ctx)) return
        createChannel(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        days.forEachIndexed { i, day ->
            val intent = Intent(ctx, MainActivity::class.java).apply {
                putExtra(EXTRA_DAY, day.toString())
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                ctx, 100 + i, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("📷 ${day.pretty()}")
                .setContentText("이날 찍은 사진 ${remaining(day)}장을 정리해 볼까요?")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(1000 + i, n)
        }
    }
}

/** 매일 오전 9시쯤 실행: 무작위 날짜 3개를 새로 뽑고 알림 3개를 띄움 */
class DailyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        if (!PhotoRepo.hasAccess(ctx)) return Result.success()
        val store = Store(ctx)
        val reviewed = store.reviewed
        val photos = PhotoRepo.load(ctx)
        val days = PhotoRepo.todayPicks(store, photos, reviewed, force = true)
        val left = photos.filter { it.id !in reviewed }.groupingBy { it.day }.eachCount()
        Notifier.post(ctx, days) { left[it] ?: 0 }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(9, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val delay = Duration.between(now, next).toMinutes()
            val req = PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delay, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork("daily_pick", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
