package com.glassschedule.android

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

object Storage {
    private const val PREFS = "glass_schedule_prefs"
    private const val KEY_SCHEDULE = "schedule_json"
    private const val BG_FILE = "blurred_bg.jpg"
    private const val RAW_BG_FILE = "raw_bg.jpg"

    fun loadSchedule(context: Context): ScheduleData {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SCHEDULE, null) ?: return ScheduleData.sample()
        return try {
            ScheduleData.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            ScheduleData.sample()
        }
    }

    fun saveSchedule(context: Context, schedule: ScheduleData) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SCHEDULE, schedule.toJson().toString()).apply()
        refreshAll(context)
    }

    fun loadConfig(context: Context): AppConfig {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppConfig(
            apiKey = p.getString("apiKey", "") ?: "",
            userName = p.getString("userName", "") ?: "",
            userClass = p.getString("userClass", "") ?: "",
            template = WidgetTemplate.fromKey(p.getString("template", "glass")),
            style = p.getString("style", "dark") ?: "dark",
            accent = AccentPreset.fromKey(p.getString("accent", "red")),
            glowLevel = GlowLevel.fromKey(p.getString("glowLevel", "medium")),
            cornerRadiusDp = p.getInt("cornerRadiusDp", 24),
            bgDimAlpha = p.getInt("bgDimAlpha", 125),
            bgBlurLevel = p.getInt("bgBlurLevel", 14),
            minimalWidget = p.getBoolean("minimalWidget", false),
            exactTimerFormat = p.getBoolean("exactTimerFormat", true),
            bellAlertMinutes = p.getInt("bellAlertMinutes", 3),
            onlyBefore15 = p.getBoolean("onlyBefore15", false),
            widgetDayOffset = p.getInt("widgetDayOffset", 0),
            widgetShowFull = p.getBoolean("widgetShowFull", false),
            aodEnabled = p.getBoolean("aodEnabled", false),
        )
    }

    fun saveConfig(context: Context, cfg: AppConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("apiKey", cfg.apiKey)
            .putString("userName", cfg.userName)
            .putString("userClass", cfg.userClass)
            .putString("template", cfg.template.key)
            .putString("style", cfg.style)
            .putString("accent", cfg.accent.key)
            .putString("glowLevel", cfg.glowLevel.key)
            .putInt("cornerRadiusDp", cfg.cornerRadiusDp)
            .putInt("bgDimAlpha", cfg.bgDimAlpha)
            .putInt("bgBlurLevel", cfg.bgBlurLevel)
            .putBoolean("minimalWidget", cfg.minimalWidget)
            .putBoolean("exactTimerFormat", cfg.exactTimerFormat)
            .putInt("bellAlertMinutes", cfg.bellAlertMinutes)
            .putBoolean("onlyBefore15", cfg.onlyBefore15)
            .putInt("widgetDayOffset", cfg.widgetDayOffset)
            .putBoolean("widgetShowFull", cfg.widgetShowFull)
            .putBoolean("aodEnabled", cfg.aodEnabled)
            .apply()
        refreshAll(context)
    }

    fun loadBackgroundBitmap(context: Context): Bitmap? {
        val f = File(context.filesDir, BG_FILE)
        if (!f.exists()) return null
        return BitmapFactory.decodeFile(f.absolutePath)
    }

    fun saveBlurredBackground(context: Context, source: Bitmap) {
        val targetW = 720
        val targetH = 340

        // 1. Center-crop to 720x340 and save raw cropped version for live re-blurring
        val cropped = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val c1 = Canvas(cropped)
        val scale = maxOf(targetW.toFloat() / source.width, targetH.toFloat() / source.height)
        val sw = (targetW / scale).toInt().coerceAtMost(source.width)
        val sh = (targetH / scale).toInt().coerceAtMost(source.height)
        val left = (source.width - sw) / 2
        val top = (source.height - sh) / 2
        c1.drawBitmap(source, Rect(left, top, left + sw, top + sh), Rect(0, 0, targetW, targetH), Paint(Paint.FILTER_BITMAP_FLAG))

        FileOutputStream(File(context.filesDir, RAW_BG_FILE)).use { out ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        cropped.recycle()

        reprocessBackground(context)
    }

    fun reprocessBackground(context: Context) {
        val rawFile = File(context.filesDir, RAW_BG_FILE)
        if (!rawFile.exists()) return
        val cropped = BitmapFactory.decodeFile(rawFile.absolutePath) ?: return
        val cfg = loadConfig(context)
        val targetW = cropped.width
        val targetH = cropped.height

        // Уровень размытия 0..24: чем выше, тем мягче
        val blur = cfg.bgBlurLevel.coerceIn(0, 24)
        val processed = if (blur == 0) {
            cropped.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            val div = 2f + blur * 0.7f
            val tinyW = (targetW / div).toInt().coerceAtLeast(24)
            val tinyH = (targetH / div).toInt().coerceAtLeast(12)
            val tiny = Bitmap.createScaledBitmap(cropped, tinyW, tinyH, true)
            val up = Bitmap.createScaledBitmap(tiny, targetW, targetH, true)
            tiny.recycle()
            up
        }
        cropped.recycle()

        val dim = cfg.bgDimAlpha.coerceIn(30, 210)
        val c2 = Canvas(processed)
        val overlayPaint = Paint()
        overlayPaint.shader = LinearGradient(
            0f, 0f, targetW.toFloat(), targetH.toFloat(),
            Color.argb(dim, 0, 0, 0),
            Color.argb((dim + 35).coerceAtMost(230), 0, 0, 0),
            Shader.TileMode.CLAMP
        )
        c2.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), overlayPaint)

        FileOutputStream(File(context.filesDir, BG_FILE)).use { out ->
            processed.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        processed.recycle()
        refreshAll(context)
    }

    fun deleteBackground(context: Context) {
        File(context.filesDir, BG_FILE).delete()
        File(context.filesDir, RAW_BG_FILE).delete()
        refreshAll(context)
    }

    fun refreshAll(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val ids = mgr.getAppWidgetIds(ComponentName(context, ScheduleWidgetProvider::class.java))
        for (id in ids) {
            ScheduleWidgetProvider.updateWidget(context, mgr, id)
        }
        val cfg = loadConfig(context)
        if (cfg.aodEnabled) {
            AodNotificationHelper.showOrUpdate(context)
        }
        BellAlertScheduler.scheduleNext(context)
    }
}
