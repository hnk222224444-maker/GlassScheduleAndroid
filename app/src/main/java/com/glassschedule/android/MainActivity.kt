package com.glassschedule.android

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    // Apple iOS 26 / Telegram Dark Palette
    private val iosBg = Color.parseColor("#000000")
    private val iosCard = Color.parseColor("#1C1C1E")
    private val iosCardElev = Color.parseColor("#2C2C2E")
    private val iosSep = Color.parseColor("#2E2E30")
    private val iosMuted = Color.parseColor("#8E8E93")
    private val iosBlue = Color.parseColor("#0A84FF")
    private val iosGreen = Color.parseColor("#30D158")
    private val iosOrange = Color.parseColor("#FF9F0A")
    private val iosRed = Color.parseColor("#FF453A")
    private val iosIndigo = Color.parseColor("#5E5CE6")
    private val iosPurple = Color.parseColor("#BF5AF2")

    private lateinit var contentContainer: LinearLayout
    private lateinit var tabBarContainer: LinearLayout

    private lateinit var schedule: ScheduleData
    private lateinit var cfg: AppConfig
    private var activeTab = 0          // 0=Главная, 1=Расписание, 2=Виджет, 3=Настройки
    private var scheduleSubTab = 0     // 0=Уроки, 1=Кабинеты, 2=Звонки
    private var selectedDay = 1
    private var isScanning = false
    private var pendingScanMode = "schedule"
    private var previewFullSchedule = false

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp: Bitmap? ->
        if (bmp != null) runGeminiScan(bmp, pendingScanMode)
    }

    private val galleryScanLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val bmp = decodeUri(uri)
            if (bmp != null) runGeminiScan(bmp, pendingScanMode)
        }
    }

    private val bgPhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val bmp = decodeUri(uri)
            if (bmp != null) {
                cfg.style = "photo"
                Storage.saveConfig(this, cfg)
                Storage.saveBlurredBackground(this, bmp)
                toast("Размытое фото установлено на фон")
                renderAll()
            }
        }
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (cfg.aodEnabled) AodNotificationHelper.showOrUpdate(this)
            BellAlertScheduler.scheduleNext(this)
            toast("Уведомления включены")
            renderAll()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        schedule = Storage.loadSchedule(this)
        cfg = Storage.loadConfig(this)

        val root = FrameLayout(this).apply {
            setBackgroundColor(iosBg)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(104))
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        // Плавающая iOS 26 Liquid Glass капсула вкладок (как в Telegram)
        tabBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.parseColor("#E0222226"), 32f, Color.parseColor("#29FFFFFF"))
            setPadding(dp(5), dp(5), dp(5), dp(5))
            elevation = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(60),
                Gravity.BOTTOM
            ).apply {
                setMargins(dp(16), 0, dp(16), dp(18))
            }
        }
        root.addView(tabBarContainer)

        setContentView(root)
        renderAll()
    }

    private fun renderAll() {
        renderTabBar()
        contentContainer.removeAllViews()
        when (activeTab) {
            0 -> renderHomeTab()
            1 -> renderScheduleTab()
            2 -> renderWidgetTab()
            3 -> renderSettingsTab()
        }
    }

    private fun renderTabBar() {
        tabBarContainer.removeAllViews()
        val tabs = listOf("Главная", "Расписание", "Виджет", "Настройки")
        tabs.forEachIndexed { idx, label ->
            val selected = idx == activeTab
            val item = TextView(this).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(if (selected) iosBlue else Color.parseColor("#E6FFFFFF"))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = if (selected) roundedBg(Color.parseColor("#66000000"), 26f) else null
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    renderAll()
                }
            }
            tabBarContainer.addView(item)
        }
    }

    // ==================== ЖИВОЕ ПРЕВЬЮ 4x2 ВИДЖЕТА ====================

    private fun buildLiveWidgetPreview(): View {
        val accent = cfg.accent.colorInt
        val state = ScheduleEngine.computeState(schedule, cfg)
        val bgBmp = ScheduleWidgetProvider.renderWidgetBackground(this, cfg)

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(170)
            ).apply { bottomMargin = dp(16) }
        }

        frame.addView(ImageView(this).apply {
            setImageBitmap(bgBmp)
            scaleType = ImageView.ScaleType.FIT_XY
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        })

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        if (previewFullSchedule) {
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(this).apply {
                text = "‹ Назад"; textSize = 11.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                setOnClickListener { previewFullSchedule = false; renderAll() }
            })
            top.addView(TextView(this).apply {
                text = "   ${state?.dateLabel ?: "Расписание"}"; textSize = 11f; setTextColor(Color.parseColor("#CCFFFFFF")); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(Color.parseColor("#55000000"), 14f, Color.parseColor("#2EFFFFFF"))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) }
            }
            val todayNum = ScheduleEngine.weekdayNum(Calendar.getInstance())
            val lessons = ScheduleEngine.sortedLessons(schedule, todayNum, cfg.onlyBefore15)
            val lTxt = lessons.take(4).mapIndexed { i, l -> "${i + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}" }.joinToString("\n").ifEmpty { "Уроков нет" }
            val rTxt = lessons.drop(4).take(4).mapIndexed { i, l -> "${i + 5}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}" }.joinToString("\n")
            box.addView(TextView(this).apply {
                text = lTxt; textSize = 10.5f; setTextColor(Color.WHITE); setLineSpacing(dp(3).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            box.addView(TextView(this).apply {
                text = rTxt; textSize = 10.5f; setTextColor(Color.WHITE); setLineSpacing(dp(3).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            inner.addView(box)
            frame.addView(inner)
            return frame
        }

        if (cfg.template == WidgetTemplate.RING && state != null) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
                setPadding(0, 0, dp(8), 0)
            }
            val hdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (state.lesson.room.isNotBlank()) {
                hdr.addView(TextView(this).apply { text = "каб. ${state.lesson.room}  "; textSize = 11f; setTextColor(iosMuted); setTypeface(null, Typeface.BOLD) })
            }
            hdr.addView(TextView(this).apply {
                text = if (state.isBreak) state.header else "УРОК ${state.activeIndex + 1}"
                textSize = 11f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
            })
            left.addView(hdr)
            left.addView(TextView(this).apply {
                text = state.lesson.subject; textSize = 20f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            })
            val ringRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) }
            }
            val minsLeft = state.targetEpochMs?.let { ((it - System.currentTimeMillis()) / 60000L).toInt().coerceAtLeast(0) } ?: 12
            ringRow.addView(ImageView(this).apply {
                setImageBitmap(ScheduleWidgetProvider.renderRingProgressBitmap(minsLeft, 45, accent))
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            })
            val nextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
            nextCol.addView(TextView(this).apply { text = "Далее:"; textSize = 10f; setTextColor(iosMuted) })
            val next = state.upcoming.firstOrNull()
            nextCol.addView(TextView(this).apply {
                text = if (next != null) "${next.subject}${if (next.room.isNotBlank()) " (${next.room})" else ""}" else "Конец дня"
                textSize = 11.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD); maxLines = 2
            })
            ringRow.addView(nextCol)
            left.addView(ringRow)
            row.addView(left)

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setPadding(dp(6), 0, 0, 0)
                setOnClickListener { previewFullSchedule = true; renderAll() }
            }
            val dayLessons = ScheduleEngine.sortedLessons(schedule, ScheduleEngine.weekdayNum(Calendar.getInstance()), cfg.onlyBefore15)
            dayLessons.take(6).forEachIndexed { idx, l ->
                val color = when {
                    idx < state.activeIndex -> Color.parseColor("#66FFFFFF")
                    idx == state.activeIndex -> accent
                    else -> Color.parseColor("#E6FFFFFF")
                }
                right.addView(TextView(this).apply {
                    text = "${idx + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
                    textSize = 9.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(color)
                    if (idx == state.activeIndex) setTypeface(null, Typeface.BOLD)
                })
            }
            row.addView(right)
            inner.addView(row)
            frame.addView(inner)
            return frame
        }

        if (cfg.template == WidgetTemplate.PHOTO && state != null) {
            val cal = Calendar.getInstance()
            val wd = ScheduleEngine.weekdayNum(cal)
            val fullMonths = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
            inner.addView(TextView(this).apply { text = state.header; textSize = 10.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD) })
            inner.addView(TextView(this).apply { text = ScheduleEngine.dayNames[wd] ?: "ДЕНЬ"; textSize = 25f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD) })
            inner.addView(TextView(this).apply {
                text = "${cal.get(Calendar.DAY_OF_MONTH)} ${fullMonths[cal.get(Calendar.MONTH).coerceIn(0, 11)]}"
                textSize = 15f; setTextColor(Color.parseColor("#CCFFFFFF")); setTypeface(null, Typeface.BOLD)
            })
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Color.parseColor("#55000000"), 12f, Color.parseColor("#30FFFFFF"))
                setPadding(dp(10), dp(7), dp(10), dp(7))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
                setOnClickListener { previewFullSchedule = true; renderAll() }
            }
            val room = if (state.lesson.room.isNotBlank()) " · каб. ${state.lesson.room}" else ""
            bar.addView(TextView(this).apply {
                text = "${state.lesson.subject}$room"; textSize = 12f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            bar.addView(TextView(this).apply { text = state.timeDisplay; textSize = 11.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD) })
            inner.addView(bar)
            frame.addView(inner)
            return frame
        }

        if (cfg.template == WidgetTemplate.MINIMAL && state != null) {
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply {
                text = state.header; textSize = 10.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (state.lesson.room.isNotBlank()) {
                top.addView(TextView(this).apply {
                    text = "каб. ${state.lesson.room}"; textSize = 10f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                    background = roundedBg(Color.parseColor("#2AFFFFFF"), 99f)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                })
            }
            inner.addView(top)
            inner.addView(TextView(this).apply {
                text = state.lesson.subject.uppercase(); textSize = 13.5f; gravity = Gravity.CENTER; maxLines = 1
                setTextColor(Color.parseColor("#E6FFFFFF")); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            })
            inner.addView(TextView(this).apply {
                text = state.timeDisplay; textSize = 30f; gravity = Gravity.CENTER; maxLines = 1
                setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(ImageView(this).apply {
                setImageBitmap(ScheduleWidgetProvider.renderProgressBarBitmap(0.62f, accent))
                scaleType = ImageView.ScaleType.FIT_XY
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(7)).apply { topMargin = dp(6) }
            })
            val bot = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            }
            bot.addView(TextView(this).apply {
                text = state.fallbackSubtitle; textSize = 11f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val next = state.upcoming.firstOrNull()
            bot.addView(TextView(this).apply {
                text = if (next != null) "Далее: ${next.subject}" else "Последний урок"
                textSize = 11f; setTextColor(Color.parseColor("#B8FFFFFF"))
            })
            inner.addView(bot)
            frame.addView(inner)
            return frame
        }

        if (cfg.template == WidgetTemplate.SPLIT) {
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply {
                text = state?.dateLabel ?: "Расписание"; textSize = 11f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(TextView(this).apply {
                text = state?.fallbackSubtitle ?: ""; textSize = 10.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(Color.parseColor("#52000000"), 14f, Color.parseColor("#2BFFFFFF"))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(7) }
            }
            val todayNum = ScheduleEngine.weekdayNum(Calendar.getInstance())
            val lessons = ScheduleEngine.sortedLessons(schedule, todayNum, cfg.onlyBefore15)
            val activeIdx = state?.activeIndex ?: -1
            val lTxt = lessons.take(4).mapIndexed { i, l ->
                "${if (i == activeIdx) "▸ " else "${i + 1}. "}${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
            }.joinToString("\n").ifEmpty { "Уроков нет" }
            val rTxt = lessons.drop(4).take(4).mapIndexed { i, l ->
                val ri = i + 4
                "${if (ri == activeIdx) "▸ " else "${ri + 1}. "}${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
            }.joinToString("\n")
            box.addView(TextView(this).apply {
                text = lTxt; textSize = 10.5f; setTextColor(Color.WHITE); setLineSpacing(dp(4).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            box.addView(TextView(this).apply {
                text = rTxt; textSize = 10.5f; setTextColor(Color.WHITE); setLineSpacing(dp(4).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            inner.addView(box)
            frame.addView(inner)
            return frame
        }

        // Default: Liquid Glass
        if (state != null) {
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(TextView(this).apply {
                text = state.header; textSize = 10.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(TextView(this).apply {
                text = state.dateLabel; textSize = 10f; setTextColor(Color.parseColor("#E6FFFFFF")); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val body = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) }
            }
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setPadding(0, 0, dp(8), 0)
            }
            left.addView(TextView(this).apply {
                text = state.lesson.subject.uppercase(); textSize = 13.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            if (state.lesson.room.isNotBlank()) {
                left.addView(TextView(this).apply {
                    text = "каб. ${state.lesson.room}"; textSize = 9.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                    background = roundedBg(Color.parseColor("#2AFFFFFF"), 99f)
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
                })
            }
            left.addView(TextView(this).apply {
                text = state.timeDisplay; textSize = 22.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            })
            left.addView(TextView(this).apply {
                text = if (cfg.exactTimerFormat) "${state.countdownPrefix}12:04" else state.fallbackSubtitle
                textSize = 11.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
            })
            val dots = buildString {
                for (i in 0 until state.totalCount.coerceAtMost(9)) {
                    append(if (i == state.activeIndex) "● " else if (i < state.activeIndex) "◉ " else "○ ")
                }
            }.trim()
            left.addView(TextView(this).apply {
                text = dots; textSize = 11f; setTextColor(accent)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
            })
            body.addView(left)

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(Color.parseColor("#52000000"), 15f, Color.parseColor("#2BFFFFFF"))
                setPadding(dp(9), dp(8), dp(9), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(120), LinearLayout.LayoutParams.MATCH_PARENT)
                setOnClickListener { previewFullSchedule = true; renderAll() }
            }
            right.addView(TextView(this).apply { text = "ПОТОМ"; textSize = 9.5f; setTextColor(Color.parseColor("#CCFFFFFF")); setTypeface(null, Typeface.BOLD) })
            if (state.upcoming.isEmpty()) {
                right.addView(TextView(this).apply {
                    text = "Последний урок на сегодня"; textSize = 10.5f; setTextColor(Color.parseColor("#CCFFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
                })
            } else {
                state.upcoming.take(3).forEachIndexed { idx, u ->
                    right.addView(TextView(this).apply {
                        text = u.subject; textSize = if (idx == 0) 11f else 10f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        setTextColor(Color.WHITE); setTypeface(null, if (idx == 0) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(if (idx == 0) 4 else 3) }
                    })
                    right.addView(TextView(this).apply {
                        text = if (u.room.isNotBlank()) "${u.start} · каб. ${u.room}" else u.start
                        textSize = 9.5f; maxLines = 1; setTextColor(if (idx == 0) accent else Color.parseColor("#B8FFFFFF")); setTypeface(null, Typeface.BOLD)
                    })
                }
            }
            body.addView(right)
            inner.addView(body)
        }

        frame.addView(inner)
        return frame
    }

    // ==================== TAB 0: ГЛАВНАЯ (СЕГОДНЯ) ====================

    private fun renderHomeTab() {
        addLargeTitle("Сегодня")
        contentContainer.addView(buildLiveWidgetPreview())

        // Кнопка 1-тап добавления виджета на рабочий стол (решает проблему поиска в MIUI!)
        addIosBlueButton("Вынести виджет на рабочий стол") { pinWidgetToHomeScreen() }

        addSectionHeader("ИИ-СКАНЕР РАСПИСАНИЯ")
        val scanGroup = makeGroupedCard()
        if (isScanning) {
            scanGroup.addView(TextView(this).apply {
                text = "Распознаю расписание по фото..."; textSize = 15f; setTextColor(iosBlue); setPadding(dp(16), dp(14), dp(16), dp(14))
            })
        } else {
            scanGroup.addView(makeBadgeRow(iosBlue, "📷", "Сфоткать расписание", "Камера (ИИ)") {
                pendingScanMode = "schedule"; cameraLauncher.launch(null)
            })
            scanGroup.addView(makeDivider())
            scanGroup.addView(makeBadgeRow(iosGreen, "🖼", "Загрузить из галереи", "Фото (ИИ)") {
                pendingScanMode = "schedule"; galleryScanLauncher.launch("image/*")
            })
        }
        contentContainer.addView(scanGroup)

        addSectionHeader("РЕЖИМ РАБОТЫ")
        val modeGroup = makeGroupedCard()
        modeGroup.addView(makeBadgeToggleRow(iosOrange, "🕒", "Только уроки до 15:00", cfg.onlyBefore15) { checked ->
            cfg.onlyBefore15 = checked; Storage.saveConfig(this, cfg); renderAll()
        })
        modeGroup.addView(makeDivider())
        modeGroup.addView(makeBadgeToggleRow(iosIndigo, "🌙", "Экран блокировки (AOD)", cfg.aodEnabled) { checked ->
            if (!checked) {
                cfg.aodEnabled = false; Storage.saveConfig(this, cfg); AodNotificationHelper.cancel(this); renderAll()
            } else {
                cfg.aodEnabled = true; Storage.saveConfig(this, cfg)
                requestNotifPermissionIfNeeded { AodNotificationHelper.showOrUpdate(this) }
                renderAll()
            }
        })
        modeGroup.addView(makeDivider())
        val alertLabel = if (cfg.bellAlertMinutes <= 0) "Выкл" else "За ${cfg.bellAlertMinutes} мин"
        modeGroup.addView(makeBadgeRow(iosRed, "🔔", "Вибрация перед уроком", alertLabel) {
            val items = arrayOf("Выкл", "За 3 минуты до звонка", "За 5 минут до звонка")
            val vals = intArrayOf(0, 3, 5)
            AlertDialog.Builder(this).setTitle("Напоминание на перемене").setItems(items) { _, i ->
                cfg.bellAlertMinutes = vals[i]
                Storage.saveConfig(this, cfg)
                if (vals[i] > 0) requestNotifPermissionIfNeeded { BellAlertScheduler.scheduleNext(this) }
                renderAll()
            }.show()
        })
        contentContainer.addView(modeGroup)
    }

    // ==================== TAB 1: РАСПИСАНИЕ / КАБИНЕТЫ / ЗВОНКИ ====================

    private fun renderScheduleTab() {
        addLargeTitle("Расписание")
        contentContainer.addView(makeSegmentedControl(listOf("Уроки", "Кабинеты", "Звонки"), scheduleSubTab) {
            scheduleSubTab = it; renderAll()
        })

        if (scheduleSubTab == 0) {
            val dayNames = (1..6).map { ScheduleEngine.shortDays[it] ?: "" }
            contentContainer.addView(makeSegmentedControl(dayNames, selectedDay - 1) {
                selectedDay = it + 1; renderAll()
            })

            val lessons = ScheduleEngine.sortedLessons(schedule, selectedDay, cfg.onlyBefore15)
            addSectionHeader(ScheduleEngine.dayNames[selectedDay] ?: "")
            val group = makeGroupedCard()
            if (lessons.isEmpty()) {
                group.addView(TextView(this).apply {
                    text = "Нет уроков на этот день"; textSize = 14.5f; setTextColor(iosMuted); setPadding(dp(16), dp(14), dp(16), dp(14))
                })
            } else {
                val badgeColors = listOf(iosBlue, iosGreen, iosOrange, iosRed, iosPurple, iosIndigo)
                lessons.forEachIndexed { i, lesson ->
                    val room = if (lesson.room.isNotBlank()) "каб. ${lesson.room}" else "без каб."
                    group.addView(makeBadgeRow(badgeColors[i % badgeColors.size], "${i + 1}", lesson.subject, "${lesson.start} · $room") {
                        showEditLessonDialog(selectedDay, lesson)
                    })
                    if (i < lessons.lastIndex) group.addView(makeDivider())
                }
            }
            contentContainer.addView(group)
            addIosBlueButton("Добавить урок") { showEditLessonDialog(selectedDay, null) }
        } else if (scheduleSubTab == 1) {
            addSectionHeader("КАБИНЕТЫ НА ВСЮ НЕДЕЛЮ")
            val map = linkedMapOf<String, String>()
            for (d in 1..6) for (l in schedule.days[d].orEmpty()) {
                val n = l.subject.trim()
                if (n.isNotEmpty() && (!map.containsKey(n) || (map[n].isNullOrEmpty() && l.room.isNotBlank()))) map[n] = l.room
            }
            val group = makeGroupedCard()
            val entries = map.toSortedMap().entries.toList()
            entries.forEachIndexed { idx, (subj, room) ->
                group.addView(makeBadgeRow(iosIndigo, "🚪", subj, if (room.isBlank()) "Указать" else "каб. $room") {
                    showRoomBySubjectDialog(subj, room)
                })
                if (idx < entries.lastIndex) group.addView(makeDivider())
            }
            contentContainer.addView(group)
        } else {
            addSectionHeader("РАСПИСАНИЕ ЗВОНКОВ")
            val group = makeGroupedCard()
            schedule.bells.forEachIndexed { idx, bell ->
                group.addView(makeBadgeRow(iosOrange, "${idx + 1}", "${idx + 1}-й урок", "${bell.start} – ${bell.end}") {
                    showEditBellDialog(idx)
                })
                if (idx < schedule.bells.lastIndex) group.addView(makeDivider())
            }
            contentContainer.addView(group)
            addIosBlueButton("Добавить звонок") {
                schedule.bells.add(BellSlot("16:00", "16:45"))
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
            val scanBells = makeGroupedCard()
            scanBells.addView(makeBadgeRow(iosBlue, "📷", "Сфоткать звонки отдельно", "ИИ") {
                pendingScanMode = "bells"; cameraLauncher.launch(null)
            })
            contentContainer.addView(scanBells)
        }
    }

    // ==================== TAB 2: ВИДЖЕТ (ВСЕ КАСТОМИЗАЦИИ + ПОЛЗУНКИ) ====================

    private fun renderWidgetTab() {
        addLargeTitle("Виджет")
        contentContainer.addView(buildLiveWidgetPreview())

        addSectionHeader("СТИЛЬ И ФОН")
        val styleGroup = makeGroupedCard()
        styleGroup.addView(makeBadgeRow(iosIndigo, "▣", "Макет виджета", cfg.template.title) {
            val all = WidgetTemplate.entries
            AlertDialog.Builder(this).setTitle("Макет виджета").setItems(all.map { "${it.title} — ${it.subtitle}" }.toTypedArray()) { _, i ->
                cfg.template = all[i]; Storage.saveConfig(this, cfg); renderAll()
            }.show()
        })
        styleGroup.addView(makeDivider())
        val bgMap = mapOf("photo" to "Своё фото", "dark" to "Тёмный", "clear" to "Liquid Glass")
        styleGroup.addView(makeBadgeRow(iosBlue, "◐", "Стиль фона", bgMap[cfg.style] ?: "Тёмный") {
            val items = arrayOf("Своё размытое фото", "Тёмное стекло", "Liquid Glass (прозрачный)")
            val keys = arrayOf("photo", "dark", "clear")
            AlertDialog.Builder(this).setTitle("Стиль фона").setItems(items) { _, i ->
                cfg.style = keys[i]; Storage.saveConfig(this, cfg); renderAll()
            }.show()
        })
        styleGroup.addView(makeDivider())
        styleGroup.addView(makeBadgeRow(iosOrange, "🖼", "Выбрать своё фото на фон", "Галерея") {
            bgPhotoLauncher.launch("image/*")
        })
        contentContainer.addView(styleGroup)

        // Ползунки: Размытие, Затемнение, Скругление углов (14–30 dp)
        addSectionHeader("ТОНКАЯ НАСТРОЙКА ФОНА И УГЛОВ")
        val slidersGroup = makeGroupedCard()
        slidersGroup.addView(makeSliderRow("Размытие фото", cfg.bgBlurLevel, 0, 24, "${cfg.bgBlurLevel}") { v ->
            cfg.bgBlurLevel = v; Storage.saveConfig(this, cfg); Storage.reprocessBackground(this); renderAll()
        })
        slidersGroup.addView(makeDivider())
        slidersGroup.addView(makeSliderRow("Затемнение фото", cfg.bgDimAlpha - 40, 0, 170, "${((cfg.bgDimAlpha - 40) * 100 / 170)}%") { v ->
            cfg.bgDimAlpha = v + 40; Storage.saveConfig(this, cfg); Storage.reprocessBackground(this); renderAll()
        })
        slidersGroup.addView(makeDivider())
        slidersGroup.addView(makeSliderRow("Скругление углов", cfg.cornerRadiusDp - 14, 0, 16, "${cfg.cornerRadiusDp} dp") { v ->
            cfg.cornerRadiusDp = v + 14; Storage.saveConfig(this, cfg); renderAll()
        })
        contentContainer.addView(slidersGroup)

        // Цвет подсветки и уровень Glow
        addSectionHeader("ЦВЕТ И GLOW")
        val glowGroup = makeGroupedCard()
        val colorScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (preset in AccentPreset.entries) {
            val selected = preset == cfg.accent
            colorRow.addView(View(this).apply {
                background = roundedBg(preset.colorInt, 99f, if (selected) Color.WHITE else Color.parseColor("#33FFFFFF")).apply {
                    if (selected) setStroke(dp(3), Color.WHITE)
                }
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
                setOnClickListener {
                    cfg.accent = preset; Storage.saveConfig(this@MainActivity, cfg); renderAll()
                }
            })
        }
        colorScroll.addView(colorRow)
        glowGroup.addView(colorScroll)

        val glowWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(2), dp(12), dp(12))
        }
        val glowIdx = GlowLevel.entries.indexOf(cfg.glowLevel).coerceAtLeast(0)
        glowWrap.addView(makeSegmentedControl(GlowLevel.entries.map { it.title }, glowIdx, bottomMarginDp = 0, bgColor = iosCardElev) { i ->
            cfg.glowLevel = GlowLevel.entries[i]; Storage.saveConfig(this, cfg); renderAll()
        })
        glowGroup.addView(glowWrap)
        contentContainer.addView(glowGroup)

        // Минимализм и формат отсчёта
        addSectionHeader("ОТОБРАЖЕНИЕ")
        val dispGroup = makeGroupedCard()
        dispGroup.addView(makeBadgeToggleRow(iosPurple, "✦", "Скрыть кнопки ‹ › ✨ (минимализм)", cfg.minimalWidget) { checked ->
            cfg.minimalWidget = checked; Storage.saveConfig(this, cfg); renderAll()
        })
        dispGroup.addView(makeDivider())
        dispGroup.addView(makeBadgeToggleRow(iosGreen, "⏱", "Точный таймер (12:04 вместо 12 мин)", cfg.exactTimerFormat) { checked ->
            cfg.exactTimerFormat = checked; Storage.saveConfig(this, cfg); renderAll()
        })
        contentContainer.addView(dispGroup)
    }

    // ==================== TAB 3: НАСТРОЙКИ ====================

    private fun renderSettingsTab() {
        addLargeTitle("Настройки")

        val profGroup = makeGroupedCard()
        val pName = cfg.userName.ifBlank { "Профиль ученика" }
        val pClass = cfg.userClass.ifBlank { "Указать класс" }
        profGroup.addView(makeBadgeRow(iosBlue, "👤", pName, pClass) { showProfileDialog() })
        contentContainer.addView(profGroup)

        addSectionHeader("ИИ-СКАНЕР (GEMINI API)")
        val apiGroup = makeGroupedCard()
        apiGroup.addView(makeBadgeRow(iosGreen, "🔑", "Свой API-ключ Gemini", if (cfg.apiKey.isBlank()) "Не задан" else "Настроен") {
            showApiKeyDialog()
        })
        apiGroup.addView(makeDivider())
        apiGroup.addView(makeBadgeRow(iosBlue, "✓", "Проверить подключение", "Тест") {
            lifecycleScope.launch {
                val (_, msg) = GeminiScanner.testKey(cfg.apiKey)
                toast(msg)
            }
        })
        apiGroup.addView(makeDivider())
        apiGroup.addView(makeBadgeRow(iosOrange, "?", "Инструкция: как получить ключ", "Бесплатно") {
            showApiGuideDialog()
        })
        contentContainer.addView(apiGroup)

        addSectionHeader("ДРУЗЬЯ И КОД")
        val shareGroup = makeGroupedCard()
        shareGroup.addView(makeBadgeRow(iosPurple, "↗", "Отправить всё другу", "GLASS1") {
            shareText(ScheduleEngine.encodeShareCode(cfg.userName, schedule, cfg, includeDesign = true))
        })
        shareGroup.addView(makeDivider())
        shareGroup.addView(makeBadgeRow(iosIndigo, "↘", "Импортировать код от друга", "Вставить") {
            showImportDialog()
        })
        shareGroup.addView(makeDivider())
        shareGroup.addView(makeBadgeRow(iosMuted, "</>", "Код виджета (JSON)", "Редактор") {
            showCodeEditorDialog()
        })
        contentContainer.addView(shareGroup)
    }

    // ==================== 1-ТАП ЗАКРЕПЛЕНИЕ ВИДЖЕТА НА РАБОЧЕМ СТОЛЕ ====================

    private fun pinWidgetToHomeScreen() {
        val mgr = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, ScheduleWidgetProvider::class.java)
        if (mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(provider, null, null)
            toast("Подтверди добавление виджета на экран")
        } else {
            toast("Зажми рабочий стол → Виджеты → Виджеты Android → GlassSchedule")
        }
    }

    private fun requestNotifPermissionIfNeeded(onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onGranted()
        }
    }

    // ==================== ДИАЛОГИ ====================

    private fun showCodeEditorDialog() {
        val et = EditText(this).apply {
            setText(cfg.toEditableCodeJson())
            typeface = Typeface.MONOSPACE
            textSize = 12f
            minLines = 10
        }
        AlertDialog.Builder(this)
            .setTitle("Код виджета (JSON)")
            .setView(et)
            .setPositiveButton("Применить") { _, _ ->
                if (cfg.applyEditableCodeJson(et.text.toString())) {
                    Storage.saveConfig(this, cfg)
                    Storage.reprocessBackground(this)
                    toast("Код применён")
                    renderAll()
                } else {
                    toast("Ошибка синтаксиса JSON")
                }
            }
            .setNeutralButton("Копировать") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("GlassSchedule JSON", et.text.toString()))
                toast("JSON скопирован")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showEditLessonDialog(day: Int, existing: Lesson?) {
        val list = schedule.days.getOrPut(day) { mutableListOf() }
        val defaultBell = schedule.bells.getOrNull(list.size) ?: BellSlot("08:30", "09:15")
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val etSubj = EditText(this).apply { hint = "Предмет"; setText(existing?.subject ?: "") }
        val etRoom = EditText(this).apply { hint = "Кабинет"; setText(existing?.room ?: "") }
        val etStart = EditText(this).apply { hint = "Начало (08:30)"; setText(existing?.start ?: defaultBell.start) }
        val etEnd = EditText(this).apply { hint = "Конец (09:15)"; setText(existing?.end ?: defaultBell.end) }
        layout.addView(etSubj); layout.addView(etRoom); layout.addView(etStart); layout.addView(etEnd)

        val b = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Новый урок" else "Изменить урок")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val subj = etSubj.text.toString().trim()
                if (subj.isEmpty()) return@setPositiveButton
                val room = etRoom.text.toString().trim()
                val start = ScheduleEngine.normalizeTime(etStart.text.toString()) ?: defaultBell.start
                val end = ScheduleEngine.normalizeTime(etEnd.text.toString()) ?: defaultBell.end
                if (existing != null) {
                    existing.subject = subj; existing.room = room; existing.start = start; existing.end = end
                } else {
                    list.add(Lesson(subject = subj, room = room, start = start, end = end))
                }
                list.sortBy { ScheduleEngine.toMinutes(it.start) ?: 0 }
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
            .setNegativeButton("Отмена", null)
        if (existing != null) {
            b.setNeutralButton("Удалить") { _, _ ->
                list.removeAll { it.id == existing.id }
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
        }
        b.show()
    }

    private fun showRoomBySubjectDialog(subject: String, currentRoom: String) {
        val et = EditText(this).apply { hint = "Номер кабинета"; setText(currentRoom) }
        AlertDialog.Builder(this).setTitle(subject).setMessage("Проставится у всех уроков этого предмета за неделю:").setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                val r = et.text.toString().trim()
                for (d in 1..6) for (l in schedule.days[d].orEmpty()) if (l.subject.trim() == subject) l.room = r
                Storage.saveSchedule(this, schedule); renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showEditBellDialog(index: Int) {
        val bell = schedule.bells[index]
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val etStart = EditText(this).apply { hint = "Начало (08:30)"; setText(bell.start) }
        val etEnd = EditText(this).apply { hint = "Конец (09:15)"; setText(bell.end) }
        layout.addView(etStart); layout.addView(etEnd)
        AlertDialog.Builder(this).setTitle("Звонок ${index + 1}-го урока").setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val s = ScheduleEngine.normalizeTime(etStart.text.toString())
                val e = ScheduleEngine.normalizeTime(etEnd.text.toString())
                if (s == null || e == null) { toast("Формат ЧЧ:ММ"); return@setPositiveButton }
                bell.start = s; bell.end = e
                for (d in 1..6) {
                    val arr = schedule.days[d] ?: continue
                    if (index < arr.size) { arr[index].start = s; arr[index].end = e }
                }
                Storage.saveSchedule(this, schedule); renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showProfileDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val etName = EditText(this).apply { hint = "Имя"; setText(cfg.userName) }
        val etClass = EditText(this).apply { hint = "Класс (например, 9Б)"; setText(cfg.userClass) }
        layout.addView(etName); layout.addView(etClass)
        AlertDialog.Builder(this).setTitle("Профиль").setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                cfg.userName = etName.text.toString().trim()
                cfg.userClass = etClass.text.toString().trim()
                Storage.saveConfig(this, cfg); renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showApiGuideDialog() {
        val guideText = """
Для распознавания расписания по фото используется официальный бесплатный API от Google AI Studio.
Карту привязывать не нужно — ключ хранится только на вашем телефоне и никуда не передаётся.

1. Нажмите «Открыть Google AI Studio» ниже (если сайт недоступен в вашем регионе, включите VPN на время получения ключа).
2. Войдите в обычный Google-аккаунт.
3. Нажмите «Create API key» и подтвердите создание проекта.
4. Скопируйте ключ (начинается с AIza...) и вставьте его в «Свой API-ключ Gemini».

Важно:
• Полностью бесплатно (Google Free Tier, списаний нет).
• Интернет и ключ нужны только при сканировании фото. Виджет и перемены работают офлайн.
• Расписание можно заполнять и полностью вручную без ключа.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Как получить бесплатный API-ключ")
            .setMessage(guideText)
            .setPositiveButton("Открыть Google AI Studio") { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
            }
            .setNeutralButton("Ввести ключ") { _, _ -> showApiKeyDialog() }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun showApiKeyDialog() {
        val et = EditText(this).apply {
            hint = "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(cfg.apiKey)
        }
        AlertDialog.Builder(this)
            .setTitle("Личный API-ключ Gemini")
            .setMessage("Официальный бесплатный ключ Google AI Studio. Хранится только локально на вашем устройстве.")
            .setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                cfg.apiKey = et.text.toString().trim(); Storage.saveConfig(this, cfg); renderAll()
            }
            .setNeutralButton("Инструкция") { _, _ -> showApiGuideDialog() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showImportDialog() {
        val et = EditText(this).apply { hint = "Вставь код GLASS1:... или JSON" }
        AlertDialog.Builder(this).setTitle("Импорт кода").setView(et)
            .setPositiveButton("Применить") { _, _ ->
                val raw = et.text.toString().trim()
                if (raw.startsWith("{") && cfg.applyEditableCodeJson(raw)) {
                    Storage.saveConfig(this, cfg); Storage.reprocessBackground(this); toast("JSON-тема применена"); renderAll(); return@setPositiveButton
                }
                val obj = ScheduleEngine.decodeShareCode(raw)
                if (obj == null) { toast("Неверный код"); return@setPositiveButton }
                obj.optJSONObject("schedule")?.let {
                    schedule = ScheduleData.fromJson(it); Storage.saveSchedule(this, schedule)
                }
                if (obj.has("template")) cfg.template = WidgetTemplate.fromKey(obj.optString("template"))
                if (obj.has("style")) cfg.style = obj.optString("style", cfg.style)
                if (obj.has("accent")) cfg.accent = AccentPreset.fromKey(obj.optString("accent"))
                if (obj.has("glow")) cfg.glowLevel = GlowLevel.fromKey(obj.optString("glow"))
                if (obj.has("cornerRadius")) cfg.cornerRadiusDp = obj.optInt("cornerRadius", 24)
                if (obj.has("dimStrength")) cfg.bgDimAlpha = obj.optInt("dimStrength", 125)
                if (obj.has("onlyBefore15")) cfg.onlyBefore15 = obj.optBoolean("onlyBefore15")
                Storage.saveConfig(this, cfg); Storage.reprocessBackground(this)
                toast("Пресет применён"); renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    // ==================== APPLE / TELEGRAM UI COMPONENTS ====================

    private fun addLargeTitle(text: String) {
        contentContainer.addView(TextView(this).apply {
            this.text = text; textSize = 31f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            letterSpacing = -0.02f; setPadding(dp(2), 0, 0, dp(12))
        })
    }

    private fun addSectionHeader(text: String) {
        contentContainer.addView(TextView(this).apply {
            this.text = text.uppercase(); textSize = 11.5f; setTextColor(iosMuted); letterSpacing = 0.05f
            setPadding(dp(14), dp(6), dp(14), dp(6))
        })
    }

    private fun makeGroupedCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(iosCard, 22f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
    }

    private fun makeDivider(): View {
        return View(this).apply {
            setBackgroundColor(iosSep)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = dp(58)
            }
        }
    }

    private fun makeBadge(color: Int, glyph: String): TextView {
        return TextView(this).apply {
            text = glyph; textSize = 13.5f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            background = roundedBg(color, 8f)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(13) }
        }
    }

    private fun makeBadgeRow(badgeColor: Int, glyph: String, title: String, value: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(12))
            setOnClickListener { onClick() }
            addView(makeBadge(badgeColor, glyph))
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 15.5f; setTextColor(Color.WHITE)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (value.isNotBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = value; textSize = 14f; setTextColor(iosMuted); setPadding(dp(8), 0, dp(6), 0)
                })
            }
            addView(TextView(this@MainActivity).apply {
                text = "›"; textSize = 19f; setTextColor(Color.parseColor("#5A5A5E"))
            })
        }
    }

    private fun makeBadgeToggleRow(badgeColor: Int, glyph: String, title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(10), dp(15), dp(10))
            addView(makeBadge(badgeColor, glyph))
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 15f; setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch(this@MainActivity).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
            })
        }
    }

    private fun makeSliderRow(title: String, progressVal: Int, minVal: Int, maxVal: Int, labelVal: String, onDone: (Int) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            val top = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            val tvTitle = TextView(this@MainActivity).apply {
                text = title; textSize = 14.5f; setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvVal = TextView(this@MainActivity).apply {
                text = labelVal; textSize = 13.5f; setTextColor(iosMuted)
            }
            top.addView(tvTitle); top.addView(tvVal)
            addView(top)

            addView(SeekBar(this@MainActivity).apply {
                max = maxVal - minVal
                progress = (progressVal - minVal).coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        onDone((sb?.progress ?: 0) + minVal)
                    }
                })
            })
        }
    }

    private fun makeSegmentedControl(items: List<String>, selectedIndex: Int, bottomMarginDp: Int = 14, bgColor: Int = iosCard, onSelect: (Int) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(bgColor, 99f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(bottomMarginDp) }

            items.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                addView(TextView(this@MainActivity).apply {
                    text = label; textSize = 12.5f; gravity = Gravity.CENTER
                    setTextColor(if (selected) Color.WHITE else iosMuted)
                    if (selected) setTypeface(null, Typeface.BOLD)
                    background = if (selected) roundedBg(Color.parseColor("#3A3A3C"), 99f) else null
                    setPadding(dp(4), dp(7), dp(4), dp(7))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { onSelect(idx) }
                })
            }
        }
    }

    private fun addIosBlueButton(text: String, onClick: () -> Unit) {
        contentContainer.addView(TextView(this).apply {
            this.text = text; textSize = 15.5f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            background = roundedBg(iosBlue, 16f)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
            setOnClickListener { onClick() }
        })
    }

    // ==================== ХЕЛПЕРЫ ====================

    private fun runGeminiScan(bmp: Bitmap, mode: String) {
        isScanning = true; renderAll()
        lifecycleScope.launch {
            try {
                val updated = GeminiScanner.scanPhoto(bmp, cfg.apiKey, mode, schedule)
                schedule = updated
                Storage.saveSchedule(this@MainActivity, schedule)
                toast("Готово! Распознано уроков: ${schedule.days.values.sumOf { it.size }}")
            } catch (e: Exception) {
                toast("Ошибка: ${e.message}")
            } finally {
                isScanning = false; renderAll()
            }
        }
    }

    private fun shareText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("GlassSchedule", text))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
        }, "Поделиться с другом"))
    }

    private fun decodeUri(uri: Uri): Bitmap? = try {
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) { null }

    private fun roundedBg(fill: Int, radiusDp: Float, strokeColor: Int = Color.TRANSPARENT): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            if (strokeColor != Color.TRANSPARENT) setStroke(dp(1), strokeColor)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
