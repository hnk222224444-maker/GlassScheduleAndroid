package com.glassschedule.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.util.Calendar

class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val cfg = Storage.loadConfig(context)
        when (intent.action) {
            ACTION_PREV_DAY -> {
                cfg.widgetDayOffset = (cfg.widgetDayOffset - 1).coerceAtLeast(-2)
                Storage.saveConfig(context, cfg)
            }
            ACTION_NEXT_DAY -> {
                cfg.widgetDayOffset = (cfg.widgetDayOffset + 1).coerceAtMost(6)
                Storage.saveConfig(context, cfg)
            }
            ACTION_RESET_DAY -> {
                cfg.widgetDayOffset = 0
                Storage.saveConfig(context, cfg)
            }
            ACTION_TOGGLE_FULL -> {
                cfg.widgetShowFull = !cfg.widgetShowFull
                Storage.saveConfig(context, cfg)
            }
            ACTION_CYCLE_COLOR -> {
                val all = AccentPreset.entries
                val next = all[(all.indexOf(cfg.accent) + 1) % all.size]
                cfg.accent = next
                Storage.saveConfig(context, cfg)
            }
            ACTION_TOGGLE_15 -> {
                cfg.onlyBefore15 = !cfg.onlyBefore15
                Storage.saveConfig(context, cfg)
            }
        }
    }

    companion object {
        const val ACTION_PREV_DAY = "com.glassschedule.android.ACTION_PREV_DAY"
        const val ACTION_NEXT_DAY = "com.glassschedule.android.ACTION_NEXT_DAY"
        const val ACTION_RESET_DAY = "com.glassschedule.android.ACTION_RESET_DAY"
        const val ACTION_TOGGLE_FULL = "com.glassschedule.android.ACTION_TOGGLE_FULL"
        const val ACTION_CYCLE_COLOR = "com.glassschedule.android.ACTION_CYCLE_COLOR"
        const val ACTION_TOGGLE_15 = "com.glassschedule.android.ACTION_TOGGLE_15"

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, ScheduleWidgetProvider::class.java).apply { this.action = action }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun openAppIntent(context: Context): PendingIntent {
            return PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        internal fun renderWidgetBackground(context: Context, cfg: AppConfig): Bitmap {
            val w = 720
            val h = 340
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val clipPath = Path().apply { addRoundRect(rect, 46f, 46f, Path.Direction.CW) }
            canvas.clipPath(clipPath)

            val bgPhoto = if (cfg.style == "photo") Storage.loadBackgroundBitmap(context) else null
            if (bgPhoto != null) {
                canvas.drawBitmap(bgPhoto, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            } else if (cfg.style == "clear") {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    Color.argb(120, 40, 40, 52),
                    Color.argb(145, 18, 18, 26),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, p)
            } else {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    Color.parseColor("#24222E"),
                    Color.parseColor("#121118"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, p)
            }

            // Мягкое аппаратное Glow-свечение без лагов и расхода АКБ
            if (cfg.glowLevel != GlowLevel.OFF && cfg.accent != AccentPreset.WHITE) {
                val glowAlpha = (cfg.glowLevel.alpha * 0.35f).toInt().coerceIn(20, 95)
                val accent = cfg.accent.colorInt
                val glowColor = Color.argb(glowAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                glowPaint.shader = RadialGradient(
                    w * 0.22f, h * 0.48f, w * 0.42f,
                    glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, glowPaint)
            }

            // Тонкая стеклянная обводка
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.argb(72, 255, 255, 255)
            }
            canvas.drawRoundRect(RectF(1.5f, 1.5f, w - 1.5f, h - 1.5f), 45f, 45f, border)
            return out
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val schedule = Storage.loadSchedule(context)
            val cfg = Storage.loadConfig(context)
            val state = ScheduleEngine.computeState(schedule, cfg)
            val accentColor = cfg.accent.colorInt
            val bgBmp = renderWidgetBackground(context, cfg)

            if (cfg.widgetShowFull) {
                val rv = RemoteViews(context.packageName, R.layout.widget_schedule_full)
                rv.setImageViewBitmap(R.id.widget_bg_full, bgBmp)

                val targetCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, cfg.widgetDayOffset) }
                val dayNum = ScheduleEngine.weekdayNum(targetCal)
                val lessons = ScheduleEngine.sortedLessons(schedule, dayNum, cfg.onlyBefore15)
                rv.setTextViewText(R.id.tv_full_date, ScheduleEngine.formattedDate(targetCal))
                rv.setTextViewText(R.id.btn_toggle_15, if (cfg.onlyBefore15) "до 15:00" else "все")

                if (lessons.isEmpty()) {
                    rv.setTextViewText(R.id.tv_col_left, "На этот день уроков нет")
                    rv.setTextViewText(R.id.tv_col_right, "")
                } else {
                    val leftText = lessons.take(4).mapIndexed { i, l ->
                        val r = if (l.room.isNotBlank()) " (${l.room})" else ""
                        "${i + 1}. ${l.subject}$r"
                    }.joinToString("\n")
                    val rightText = lessons.drop(4).take(4).mapIndexed { i, l ->
                        val r = if (l.room.isNotBlank()) " (${l.room})" else ""
                        "${i + 5}. ${l.subject}$r"
                    }.joinToString("\n")
                    rv.setTextViewText(R.id.tv_col_left, leftText)
                    rv.setTextViewText(R.id.tv_col_right, rightText)
                }

                rv.setOnClickPendingIntent(R.id.btn_back, actionPendingIntent(context, ACTION_TOGGLE_FULL, 10))
                rv.setOnClickPendingIntent(R.id.btn_toggle_15, actionPendingIntent(context, ACTION_TOGGLE_15, 11))
                rv.setOnClickPendingIntent(R.id.btn_prev_full, actionPendingIntent(context, ACTION_PREV_DAY, 12))
                rv.setOnClickPendingIntent(R.id.btn_next_full, actionPendingIntent(context, ACTION_NEXT_DAY, 13))
                manager.updateAppWidget(widgetId, rv)
                return
            }

            val rv = RemoteViews(context.packageName, R.layout.widget_schedule)
            rv.setImageViewBitmap(R.id.widget_bg, bgBmp)

            if (state != null) {
                rv.setTextViewText(R.id.tv_header, state.header)
                rv.setTextColor(R.id.tv_header, accentColor)
                val dateTxt = if (cfg.widgetDayOffset == 0) state.dateLabel else "↩ ${state.dateLabel}"
                rv.setTextViewText(R.id.tv_date, dateTxt)

                rv.setTextViewText(R.id.tv_icon, ScheduleEngine.emojiForSubject(state.lesson.subject))
                rv.setTextViewText(R.id.tv_subject, state.lesson.subject.uppercase())
                if (state.lesson.room.isNotBlank()) {
                    rv.setViewVisibility(R.id.tv_room, View.VISIBLE)
                    rv.setTextViewText(R.id.tv_room, "каб. ${state.lesson.room}")
                } else {
                    rv.setViewVisibility(R.id.tv_room, View.GONE)
                }
                rv.setTextViewText(R.id.tv_time, state.timeDisplay)

                val targetMs = state.targetEpochMs
                if (targetMs != null && targetMs > System.currentTimeMillis()) {
                    val delta = targetMs - System.currentTimeMillis()
                    rv.setViewVisibility(R.id.tv_countdown_prefix, View.VISIBLE)
                    rv.setViewVisibility(R.id.chrono_timer, View.VISIBLE)
                    rv.setViewVisibility(R.id.tv_fallback_sub, View.GONE)
                    rv.setTextViewText(R.id.tv_countdown_prefix, state.countdownPrefix)
                    rv.setTextColor(R.id.chrono_timer, accentColor)
                    rv.setChronometerCountDown(R.id.chrono_timer, true)
                    rv.setChronometer(R.id.chrono_timer, SystemClock.elapsedRealtime() + delta, null, true)
                } else {
                    rv.setViewVisibility(R.id.tv_countdown_prefix, View.GONE)
                    rv.setViewVisibility(R.id.chrono_timer, View.GONE)
                    rv.setViewVisibility(R.id.tv_fallback_sub, View.VISIBLE)
                    rv.setTextViewText(R.id.tv_fallback_sub, state.fallbackSubtitle)
                }

                // Точки прогресса дня
                val dots = buildString {
                    val count = state.totalCount.coerceAtMost(9)
                    for (i in 0 until count) {
                        append(if (i == state.activeIndex) "● " else if (i < state.activeIndex) "◉ " else "○ ")
                    }
                }.trim()
                rv.setTextViewText(R.id.tv_dots, dots)
                rv.setTextColor(R.id.tv_dots, accentColor)

                // Правая карточка «ПОТОМ»
                if (state.upcoming.isEmpty()) {
                    rv.setTextViewText(R.id.tv_next_1_title, "Последний урок")
                    rv.setTextViewText(R.id.tv_next_1_meta, "на сегодня")
                    rv.setTextColor(R.id.tv_next_1_meta, accentColor)
                    rv.setTextViewText(R.id.tv_next_2, "")
                    rv.setTextViewText(R.id.tv_next_3, "")
                } else {
                    val u1 = state.upcoming[0]
                    rv.setTextViewText(R.id.tv_next_1_title, "▎${u1.subject}")
                    rv.setTextViewText(R.id.tv_next_1_meta, if (u1.room.isNotBlank()) "${u1.start} · каб. ${u1.room}" else u1.start)
                    rv.setTextColor(R.id.tv_next_1_meta, accentColor)

                    val u2 = state.upcoming.getOrNull(1)
                    rv.setTextViewText(
                        R.id.tv_next_2,
                        if (u2 != null) "${u2.subject}\n${if (u2.room.isNotBlank()) "${u2.start} · каб. ${u2.room}" else u2.start}" else ""
                    )

                    val u3 = state.upcoming.getOrNull(2)
                    rv.setTextViewText(
                        R.id.tv_next_3,
                        if (u3 != null) "${u3.subject}\n${if (u3.room.isNotBlank()) "${u3.start} · каб. ${u3.room}" else u3.start}" else ""
                    )
                }
            } else {
                rv.setTextViewText(R.id.tv_subject, "Нет уроков")
                rv.setTextViewText(R.id.tv_time, "Открой приложение")
            }

            // Интерактивные кнопки прямо на виджете
            rv.setOnClickPendingIntent(R.id.left_tap_area, openAppIntent(context))
            rv.setOnClickPendingIntent(R.id.right_card_later, actionPendingIntent(context, ACTION_TOGGLE_FULL, 1))
            rv.setOnClickPendingIntent(R.id.btn_prev, actionPendingIntent(context, ACTION_PREV_DAY, 2))
            rv.setOnClickPendingIntent(R.id.btn_next, actionPendingIntent(context, ACTION_NEXT_DAY, 3))
            rv.setOnClickPendingIntent(R.id.tv_date, actionPendingIntent(context, ACTION_RESET_DAY, 4))
            rv.setOnClickPendingIntent(R.id.btn_color, actionPendingIntent(context, ACTION_CYCLE_COLOR, 5))

            manager.updateAppWidget(widgetId, rv)
        }
    }
}
