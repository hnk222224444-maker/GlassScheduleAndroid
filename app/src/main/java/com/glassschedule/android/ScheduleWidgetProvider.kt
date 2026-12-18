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
            val radiusPx = (cfg.cornerRadiusDp.coerceIn(10, 34) * 1.9f)
            val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
            val clipPath = Path().apply { addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW) }
            canvas.clipPath(clipPath)

            val bgPhoto = if (cfg.style == "photo" || cfg.template == WidgetTemplate.PHOTO) {
                Storage.loadBackgroundBitmap(context)
            } else {
                null
            }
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
                    Color.parseColor("#1C1C22"),
                    Color.parseColor("#0D0D11"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, p)
            }

            // Мягкое аппаратное Glow-свечение без лагов и расхода АКБ
            if (cfg.glowLevel != GlowLevel.OFF && cfg.accent != AccentPreset.WHITE) {
                val glowAlpha = (cfg.glowLevel.alpha * 0.34f).toInt().coerceIn(20, 92)
                val accent = cfg.accent.colorInt
                val glowColor = Color.argb(glowAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                glowPaint.shader = RadialGradient(
                    w * 0.22f, h * 0.48f, w * 0.42f,
                    glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
                canvas.drawRect(rect, glowPaint)
            }

            // Тонкая стеклянная обводка в стиле Apple
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.argb(66, 255, 255, 255)
            }
            canvas.drawRoundRect(RectF(1.25f, 1.25f, w - 1.25f, h - 1.25f), radiusPx - 1f, radiusPx - 1f, border)
            return out
        }

        internal fun renderRingProgressBitmap(minutesLeft: Int, totalMinutes: Int, accentColor: Int): Bitmap {
            val size = 140
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val stroke = 12f
            val rect = RectF(stroke, stroke, size - stroke, size - stroke)

            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                color = Color.argb(55, 255, 255, 255)
            }
            c.drawArc(rect, 0f, 360f, false, track)

            val ratio = (minutesLeft.toFloat() / totalMinutes.coerceAtLeast(1).toFloat()).coerceIn(0.05f, 1f)
            val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                color = accentColor
            }
            c.drawArc(rect, -90f, 360f * ratio, false, arc)

            val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 46f
                isFakeBoldText = true
                textAlign = Paint.Align.CENTER
            }
            val label = if (minutesLeft > 99) "99+" else minutesLeft.coerceAtLeast(0).toString()
            val y = size / 2f - (txt.descent() + txt.ascent()) / 2f
            c.drawText(label, size / 2f, y, txt)
            return bmp
        }

        internal fun renderProgressBarBitmap(progressRatio: Float, accentColor: Int): Bitmap {
            val w = 500
            val h = 16
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(55, 255, 255, 255) }
            c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 8f, 8f, track)
            val fillW = (w * progressRatio.coerceIn(0.06f, 1f))
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
            c.drawRoundRect(RectF(0f, 0f, fillW, h.toFloat()), 8f, 8f, fill)
            return bmp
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

            // Шаблон 2: Ring Timer (стиль из TikTok-видео с кольцом-таймером и списком уроков)
            if (cfg.template == WidgetTemplate.RING) {
                val rv = RemoteViews(context.packageName, R.layout.widget_schedule_ring)
                rv.setImageViewBitmap(R.id.ring_bg, bgBmp)

                val targetCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, cfg.widgetDayOffset) }
                val dayLessons = ScheduleEngine.sortedLessons(schedule, ScheduleEngine.weekdayNum(targetCal), cfg.onlyBefore15)

                if (state != null) {
                    rv.setTextViewText(R.id.ring_room, if (state.lesson.room.isNotBlank()) "каб. ${state.lesson.room}" else "")
                    rv.setTextViewText(R.id.ring_lesson_num, if (state.isBreak) state.header else "УРОК ${state.activeIndex + 1}")
                    rv.setTextColor(R.id.ring_lesson_num, accentColor)
                    rv.setTextViewText(R.id.ring_subject, state.lesson.subject)

                    val minsLeft = state.targetEpochMs?.let { ((it - System.currentTimeMillis()) / 60000L).toInt().coerceAtLeast(0) } ?: 45
                    rv.setImageViewBitmap(R.id.ring_progress_img, renderRingProgressBitmap(minsLeft, 45, accentColor))

                    val next = state.upcoming.firstOrNull()
                    rv.setTextViewText(
                        R.id.ring_next_text,
                        if (next != null) "${next.subject}${if (next.room.isNotBlank()) " (${next.room})" else ""}" else "Конец дня"
                    )

                    val past = dayLessons.take(state.activeIndex).mapIndexed { i, l ->
                        "${i + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
                    }.joinToString("\n")
                    val curr = dayLessons.getOrNull(state.activeIndex)?.let { l ->
                        "${state.activeIndex + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
                    } ?: ""
                    val future = dayLessons.drop(state.activeIndex + 1).mapIndexed { i, l ->
                        "${state.activeIndex + 2 + i}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
                    }.joinToString("\n")

                    rv.setTextViewText(R.id.ring_list_past, past)
                    rv.setTextViewText(R.id.ring_list_current, curr)
                    rv.setTextColor(R.id.ring_list_current, accentColor)
                    rv.setTextViewText(R.id.ring_list_future, future)
                }

                val navVis = if (cfg.minimalWidget) View.GONE else View.VISIBLE
                rv.setViewVisibility(R.id.ring_btn_prev, navVis)
                rv.setViewVisibility(R.id.ring_btn_next, navVis)

                rv.setOnClickPendingIntent(R.id.ring_left_area, openAppIntent(context))
                rv.setOnClickPendingIntent(R.id.ring_right_list, actionPendingIntent(context, ACTION_TOGGLE_FULL, 20))
                rv.setOnClickPendingIntent(R.id.ring_btn_prev, actionPendingIntent(context, ACTION_PREV_DAY, 21))
                rv.setOnClickPendingIntent(R.id.ring_btn_next, actionPendingIntent(context, ACTION_NEXT_DAY, 22))
                manager.updateAppWidget(widgetId, rv)
                return
            }

            // Шаблон 3: Photo Aesthetic (крупный день недели и дата + размытое фото + строка урока)
            if (cfg.template == WidgetTemplate.PHOTO) {
                val rv = RemoteViews(context.packageName, R.layout.widget_schedule_photo)
                rv.setImageViewBitmap(R.id.photo_bg, bgBmp)

                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, cfg.widgetDayOffset) }
                val wd = ScheduleEngine.weekdayNum(cal)
                val fullMonths = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
                rv.setTextViewText(R.id.photo_weekday, ScheduleEngine.dayNames[wd] ?: "ДЕНЬ")
                rv.setTextViewText(R.id.photo_date, "${cal.get(Calendar.DAY_OF_MONTH)} ${fullMonths[cal.get(Calendar.MONTH).coerceIn(0, 11)]}")

                if (state != null) {
                    rv.setTextViewText(R.id.photo_status, state.header)
                    rv.setTextColor(R.id.photo_status, accentColor)
                    val room = if (state.lesson.room.isNotBlank()) " · каб. ${state.lesson.room}" else ""
                    rv.setTextViewText(R.id.photo_lesson, "${state.lesson.subject}$room")
                    rv.setTextViewText(R.id.photo_time, state.timeDisplay)
                    rv.setTextColor(R.id.photo_time, accentColor)
                }

                rv.setOnClickPendingIntent(R.id.photo_tap_area, openAppIntent(context))
                rv.setOnClickPendingIntent(R.id.photo_btn_full, actionPendingIntent(context, ACTION_TOGGLE_FULL, 30))
                manager.updateAppWidget(widgetId, rv)
                return
            }

            // Шаблон 4: StandBy Focus (гигантское время, прогресс-бар и ничего лишнего)
            if (cfg.template == WidgetTemplate.MINIMAL) {
                val rv = RemoteViews(context.packageName, R.layout.widget_schedule_minimal)
                rv.setImageViewBitmap(R.id.min_bg, bgBmp)

                if (state != null) {
                    rv.setTextViewText(R.id.min_status, state.header)
                    rv.setTextColor(R.id.min_status, accentColor)
                    if (state.lesson.room.isNotBlank()) {
                        rv.setViewVisibility(R.id.min_room, View.VISIBLE)
                        rv.setTextViewText(R.id.min_room, "каб. ${state.lesson.room}")
                    } else {
                        rv.setViewVisibility(R.id.min_room, View.GONE)
                    }
                    rv.setTextViewText(R.id.min_subject, state.lesson.subject.uppercase())
                    rv.setTextViewText(R.id.min_time, state.timeDisplay)
                    rv.setTextViewText(R.id.min_countdown, state.fallbackSubtitle)
                    rv.setTextColor(R.id.min_countdown, accentColor)

                    val minsLeft = state.targetEpochMs?.let { ((it - System.currentTimeMillis()) / 60000L).toInt().coerceAtLeast(0) } ?: 20
                    val ratio = 1f - (minsLeft / 45f).coerceIn(0f, 0.94f)
                    rv.setImageViewBitmap(R.id.min_progress_bar, renderProgressBarBitmap(ratio, accentColor))

                    val next = state.upcoming.firstOrNull()
                    rv.setTextViewText(
                        R.id.min_next,
                        if (next != null) "Далее: ${next.subject}${if (next.room.isNotBlank()) " (${next.room})" else ""}" else "Последний урок"
                    )
                }

                rv.setOnClickPendingIntent(R.id.min_tap_area, openAppIntent(context))
                manager.updateAppWidget(widgetId, rv)
                return
            }

            // Шаблон 5: Весь день (2 колонки всех уроков прямо на рабочем столе)
            if (cfg.template == WidgetTemplate.SPLIT) {
                val rv = RemoteViews(context.packageName, R.layout.widget_schedule_split)
                rv.setImageViewBitmap(R.id.split_bg, bgBmp)

                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, cfg.widgetDayOffset) }
                val dayLessons = ScheduleEngine.sortedLessons(schedule, ScheduleEngine.weekdayNum(cal), cfg.onlyBefore15)
                rv.setTextViewText(R.id.split_date, ScheduleEngine.formattedDate(cal))
                rv.setTextViewText(R.id.split_status, state?.fallbackSubtitle ?: "")
                rv.setTextColor(R.id.split_status, accentColor)

                val activeIdx = if (cfg.widgetDayOffset == 0) state?.activeIndex ?: -1 else -1
                if (dayLessons.isEmpty()) {
                    rv.setTextViewText(R.id.split_col_left, "На этот день уроков нет")
                    rv.setTextViewText(R.id.split_col_right, "")
                } else {
                    val leftTxt = dayLessons.take(4).mapIndexed { i, l ->
                        val mark = if (i == activeIdx) "▸ " else "${i + 1}. "
                        val r = if (l.room.isNotBlank()) " (${l.room})" else ""
                        "$mark${l.subject}$r"
                    }.joinToString("\n")
                    val rightTxt = dayLessons.drop(4).take(4).mapIndexed { i, l ->
                        val realIdx = i + 4
                        val mark = if (realIdx == activeIdx) "▸ " else "${realIdx + 1}. "
                        val r = if (l.room.isNotBlank()) " (${l.room})" else ""
                        "$mark${l.subject}$r"
                    }.joinToString("\n")
                    rv.setTextViewText(R.id.split_col_left, leftTxt)
                    rv.setTextViewText(R.id.split_col_right, rightTxt)
                }

                val navVis = if (cfg.minimalWidget) View.GONE else View.VISIBLE
                rv.setViewVisibility(R.id.split_btn_prev, navVis)
                rv.setViewVisibility(R.id.split_btn_next, navVis)

                rv.setOnClickPendingIntent(R.id.split_tap_area, openAppIntent(context))
                rv.setOnClickPendingIntent(R.id.split_btn_prev, actionPendingIntent(context, ACTION_PREV_DAY, 41))
                rv.setOnClickPendingIntent(R.id.split_btn_next, actionPendingIntent(context, ACTION_NEXT_DAY, 42))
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
                if (cfg.exactTimerFormat && targetMs != null && targetMs > System.currentTimeMillis()) {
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

            // Скрытие кнопок на виджете (чистый минимализм)
            val btnVis = if (cfg.minimalWidget) View.GONE else View.VISIBLE
            rv.setViewVisibility(R.id.btn_color, btnVis)
            rv.setViewVisibility(R.id.btn_prev, btnVis)
            rv.setViewVisibility(R.id.btn_next, btnVis)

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
