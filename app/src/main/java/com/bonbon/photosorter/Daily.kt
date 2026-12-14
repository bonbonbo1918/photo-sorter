package com.bonbon.photosorter

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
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
        val ch = NotificationChannel(CHANNEL, "오늘의 추억정리", NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = "매일 무작위로 고른 날짜의 추억을 정리하라고 알려줘요"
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
                .setContentText("이날 찍은 추억 ${remaining(day)}장을 정리해 볼까요?")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(1000 + i, n)
        }
    }
}

/** 매일 정한 시간쯤 실행: 무작위 날짜 3개를 새로 뽑고 알림 3개를 띄운 뒤, 다음 날 알림을 예약 */
class DailyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        runCatching {
            if (PhotoRepo.hasAccess(ctx)) {
                val store = Store(ctx)
                val reviewed = store.reviewed
                val photos = PhotoRepo.load(ctx)
                val days = PhotoRepo.todayPicks(store, photos, reviewed, force = true)
                val left = photos.filter { it.id !in reviewed }.groupingBy { it.day }.eachCount()
                Notifier.post(ctx, days) { left[it] ?: 0 }
            }
        }
        // 다음 날 같은 시간으로 다시 예약 (지금 작업이 끝난 뒤에 이어서)
        enqueue(ctx, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "daily_alarm"

        /**
         * 알림 예약. replace=true면 시간을 바꾼 것이니 기존 예약을 지우고 새로 잡음.
         * 앱을 열 때는 replace=false: 이미 예약돼 있으면 그대로 둠.
         */
        fun schedule(ctx: Context, replace: Boolean = false) {
            // 예전 버전의 '매일 9시 반복' 예약은 지움
            WorkManager.getInstance(ctx).cancelUniqueWork("daily_pick")
            enqueue(ctx, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
        }

        private fun enqueue(ctx: Context, policy: ExistingWorkPolicy) {
            val store = Store(ctx)
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(store.notifyHour, store.notifyMinute)
            if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1)
            val delay = Duration.between(now, next).toMillis()
            val req = OneTimeWorkRequestBuilder<DailyWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(NAME, policy, req)
        }
    }
}
