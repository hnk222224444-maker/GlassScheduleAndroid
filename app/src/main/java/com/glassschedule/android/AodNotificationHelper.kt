package com.glassschedule.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object AodNotificationHelper {
    private const val CHANNEL_ID = "glass_schedule_aod"
    private const val NOTIF_ID = 7701

    fun showOrUpdate(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Расписание на экране блокировки (AOD)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Показывает текущий урок, перемену и кабинет на экране блокировки"
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)

        val schedule = Storage.loadSchedule(context)
        val cfg = Storage.loadConfig(context)
        val state = ScheduleEngine.computeState(schedule, cfg)

        val title = if (state != null) {
            val room = if (state.lesson.room.isNotBlank()) " · каб. ${state.lesson.room}" else ""
            "${state.header}: ${state.lesson.subject}$room"
        } else {
            "GlassSchedule"
        }

        val text = if (state != null) {
            val next = state.upcoming.firstOrNull()
            val nextStr = if (next != null) {
                val nr = if (next.room.isNotBlank()) " (${next.room})" else ""
                " · Далее: ${next.subject}$nr"
            } else {
                " · Последний урок"
            }
            "${state.timeDisplay} (${state.fallbackSubtitle})$nextStr"
        } else {
            "Добавь уроки в приложении"
        }

        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .setColor(cfg.accent.colorInt)
            .build()

        mgr.notify(NOTIF_ID, notif)
    }

    fun cancel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.cancel(NOTIF_ID)
    }
}
