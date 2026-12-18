package com.glassschedule.android

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.util.Calendar

object BellAlertScheduler {
    private const val REQ_CODE = 8842

    fun scheduleNext(context: Context) {
        val mgr = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BellAlertReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mgr.cancel(pi)

        val cfg = Storage.loadConfig(context)
        if (cfg.bellAlertMinutes <= 0) return

        val schedule = Storage.loadSchedule(context)
        val now = Calendar.getInstance()
        val nowMs = now.timeInMillis
        val todayNum = ScheduleEngine.weekdayNum(now)
        val todayLessons = ScheduleEngine.sortedLessons(schedule, todayNum, cfg.onlyBefore15)

        // Ищем ближайший урок сегодня, до которого ещё > 0 мс (только на переменах и до 1-го урока)
        for (lesson in todayLessons) {
            val startMins = ScheduleEngine.toMinutes(lesson.start) ?: continue
            val target = now.clone() as Calendar
            target.set(Calendar.HOUR_OF_DAY, startMins / 60)
            target.set(Calendar.MINUTE, startMins % 60)
            target.set(Calendar.SECOND, 0)
            target.set(Calendar.MILLISECOND, 0)

            val triggerMs = target.timeInMillis - cfg.bellAlertMinutes * 60_000L
            if (triggerMs > nowMs + 5_000L) {
                val fireIntent = Intent(context, BellAlertReceiver::class.java).apply {
                    putExtra("subject", lesson.subject)
                    putExtra("room", lesson.room)
                    putExtra("start", lesson.start)
                    putExtra("mins", cfg.bellAlertMinutes)
                }
                val firePi = PendingIntent.getBroadcast(
                    context,
                    REQ_CODE,
                    fireIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                try {
                    mgr.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, firePi)
                } catch (_: Exception) {
                    mgr.set(AlarmManager.RTC_WAKEUP, triggerMs, firePi)
                }
                return
            }
        }
    }
}

class BellAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cfg = Storage.loadConfig(context)
        if (cfg.bellAlertMinutes <= 0) return

        val subject = intent.getStringExtra("subject") ?: return
        val room = intent.getStringExtra("room").orEmpty()
        val start = intent.getStringExtra("start").orEmpty()
        val mins = intent.getIntExtra("mins", cfg.bellAlertMinutes)

        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "glass_bell_alert"
        val channel = NotificationChannel(
            channelId,
            "Скоро урок (тихая вибрация)",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Тихое напоминание с вибрацией за 3–5 минут до конца перемены"
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 180, 100, 180)
        }
        mgr.createNotificationChannel(channel)

        val roomPart = if (room.isNotBlank()) " · каб. $room" else ""
        val openPi = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Скоро урок — через $mins мин")
            .setContentText("$subject$roomPart (начало в $start)")
            .setAutoCancel(true)
            .setSilent(false)
            .setVibrate(longArrayOf(0, 180, 100, 180))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPi)
            .build()

        mgr.notify(8842, notif)

        // Перепланируем на следующий урок
        BellAlertScheduler.scheduleNext(context)
    }
}
