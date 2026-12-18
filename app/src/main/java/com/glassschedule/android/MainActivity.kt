package com.glassschedule.android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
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

    // Apple iOS Dark Mode Palette
    private val iosBg = Color.parseColor("#000000")
    private val iosCard = Color.parseColor("#1C1C1E")
    private val iosCardElevated = Color.parseColor("#2C2C2E")
    private val iosSeparator = Color.parseColor("#38383A")
    private val iosSecondary = Color.parseColor("#8E8E93")
    private val iosBlue = Color.parseColor("#0A84FF")

    private lateinit var contentContainer: LinearLayout
    private lateinit var tabBarContainer: LinearLayout

    private lateinit var schedule: ScheduleData
    private lateinit var cfg: AppConfig
    private var activeTab = 0          // 0=Виджеты, 1=Расписание, 2=Код, 3=Настройки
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
                Storage.saveBlurredBackground(this, bmp)
                cfg.style = "photo"
                Storage.saveConfig(this, cfg)
                toast("Фон виджета обновлён")
                renderAll()
            }
        }
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            cfg.aodEnabled = true
            Storage.saveConfig(this, cfg)
            AodNotificationHelper.showOrUpdate(this)
            toast("Экран блокировки (AOD) включён")
            renderAll()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        schedule = Storage.loadSchedule(this)
        cfg = Storage.loadConfig(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(iosBg)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(22), dp(16), dp(28))
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        // Нижняя iOS-капсула вкладок (Liquid Glass)
        val navWrapper = FrameLayout(this).apply {
            setBackgroundColor(iosBg)
            setPadding(dp(14), dp(8), dp(14), dp(16))
        }
        tabBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.parseColor("#1C1C1E"), 24f, Color.parseColor("#2EFFFFFF"))
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        navWrapper.addView(tabBarContainer)
        root.addView(navWrapper)

        setContentView(root)
        renderAll()
    }

    private fun renderAll() {
        renderTabBar()
        contentContainer.removeAllViews()
        when (activeTab) {
            0 -> renderWidgetsTab()
            1 -> renderScheduleTab()
            2 -> renderCodeTab()
            3 -> renderSettingsTab()
        }
    }

    private fun renderTabBar() {
        tabBarContainer.removeAllViews()
        val tabs = listOf("Виджеты", "Расписание", "Код", "Настройки")
        val accent = cfg.accent.colorInt
        tabs.forEachIndexed { idx, label ->
            val selected = idx == activeTab
            val item = TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(if (selected) Color.WHITE else iosSecondary)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                background = if (selected) {
                    roundedBg(withAlpha(accent, 52), 19f, withAlpha(accent, 145))
                } else null
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    renderAll()
                }
            }
            tabBarContainer.addView(item)
        }
    }

    // ==================== ЖИВОЕ ПРЕВЬЮ ВЫБРАННОГО APPLE-ВИДЖЕТА ====================

    private fun buildLiveWidgetPreview(overrideTemplate: WidgetTemplate? = null): View {
        val activeTemplate = overrideTemplate ?: cfg.template
        val previewCfg = cfg.copy(template = activeTemplate)
        val accent = previewCfg.accent.colorInt
        val state = ScheduleEngine.computeState(schedule, previewCfg)
        val bgBmp = ScheduleWidgetProvider.renderWidgetBackground(this, previewCfg)

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(172)
            ).apply { bottomMargin = dp(14) }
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

        if (previewFullSchedule && overrideTemplate == null) {
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(makePill("‹ Назад", active = true) {
                previewFullSchedule = false
                renderAll()
            })
            top.addView(TextView(this).apply {
                text = "  ${state?.dateLabel ?: "Расписание"}"
                textSize = 11f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val box = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(Color.parseColor("#55000000"), 14f, Color.parseColor("#33FFFFFF"))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    topMargin = dp(8)
                }
            }
            val todayNum = ScheduleEngine.weekdayNum(Calendar.getInstance())
            val lessons = ScheduleEngine.sortedLessons(schedule, todayNum, previewCfg.onlyBefore15)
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

        if (activeTemplate == WidgetTemplate.RING && state != null) {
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
                hdr.addView(TextView(this).apply {
                    text = "каб. ${state.lesson.room}  "
                    textSize = 11f; setTextColor(iosSecondary); setTypeface(null, Typeface.BOLD)
                })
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
            val minsLeft = state.targetEpochMs?.let { ((it - System.currentTimeMillis()) / 60000L).toInt().coerceAtLeast(0) } ?: 14
            ringRow.addView(ImageView(this).apply {
                setImageBitmap(ScheduleWidgetProvider.renderRingProgressBitmap(minsLeft, 45, accent))
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            })
            val nextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
            nextCol.addView(TextView(this).apply { text = "Далее:"; textSize = 10f; setTextColor(iosSecondary) })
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
            }
            val dayLessons = ScheduleEngine.sortedLessons(schedule, ScheduleEngine.weekdayNum(Calendar.getInstance()), previewCfg.onlyBefore15)
            dayLessons.take(6).forEachIndexed { idx, l ->
                val color = when {
                    idx < state.activeIndex -> Color.parseColor("#66FFFFFF")
                    idx == state.activeIndex -> accent
                    else -> Color.parseColor("#E6FFFFFF")
                }
                right.addView(TextView(this).apply {
                    text = "${idx + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
                    textSize = 9.5f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setTextColor(color)
                    if (idx == state.activeIndex) setTypeface(null, Typeface.BOLD)
                })
            }
            row.addView(right)
            inner.addView(row)
            frame.addView(inner)
            return frame
        }

        if (activeTemplate == WidgetTemplate.PHOTO && state != null) {
            val cal = Calendar.getInstance()
            val wd = ScheduleEngine.weekdayNum(cal)
            val fullMonths = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
            inner.addView(TextView(this).apply {
                text = state.header; textSize = 10.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(TextView(this).apply {
                text = ScheduleEngine.dayNames[wd] ?: "ДЕНЬ"; textSize = 26f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) }
            })
            inner.addView(TextView(this).apply {
                text = "${cal.get(Calendar.DAY_OF_MONTH)} ${fullMonths[cal.get(Calendar.MONTH).coerceIn(0, 11)]}"
                textSize = 15.5f; setTextColor(Color.parseColor("#CCFFFFFF")); setTypeface(null, Typeface.BOLD)
            })
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(Color.parseColor("#55000000"), 12f, Color.parseColor("#35FFFFFF"))
                setPadding(dp(10), dp(7), dp(10), dp(7))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            }
            val room = if (state.lesson.room.isNotBlank()) " · каб. ${state.lesson.room}" else ""
            bar.addView(TextView(this).apply {
                text = "${state.lesson.subject}$room"; textSize = 12f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            bar.addView(TextView(this).apply {
                text = state.timeDisplay; textSize = 11.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
            })
            inner.addView(bar)
            frame.addView(inner)
            return frame
        }

        // Default: Liquid Glass template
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
                text = state.lesson.subject.uppercase(); textSize = 14f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            if (state.lesson.room.isNotBlank()) {
                left.addView(TextView(this).apply {
                    text = "каб. ${state.lesson.room}"; textSize = 9.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                    background = roundedBg(withAlpha(accent, 65), 99f, withAlpha(accent, 175))
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
                })
            }
            left.addView(TextView(this).apply {
                text = state.timeDisplay; textSize = 23f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
            })
            left.addView(TextView(this).apply {
                text = state.fallbackSubtitle; textSize = 11.5f; setTextColor(accent); setTypeface(null, Typeface.BOLD)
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
                background = roundedBg(Color.parseColor("#5C000000"), 14f, withAlpha(accent, 115))
                setPadding(dp(9), dp(8), dp(9), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(122), LinearLayout.LayoutParams.MATCH_PARENT)
                setOnClickListener {
                    previewFullSchedule = true
                    renderAll()
                }
            }
            right.addView(TextView(this).apply {
                text = "ПОТОМ"; textSize = 9.5f; setTextColor(Color.parseColor("#D9FFFFFF")); setTypeface(null, Typeface.BOLD)
            })
            if (state.upcoming.isEmpty()) {
                right.addView(TextView(this).apply {
                    text = "Последний урок на сегодня"; textSize = 10.5f; setTextColor(Color.parseColor("#CCFFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
                })
            } else {
                state.upcoming.take(3).forEachIndexed { idx, u ->
                    right.addView(TextView(this).apply {
                        text = if (idx == 0) "▎${u.subject}" else u.subject
                        textSize = if (idx == 0) 11f else 10f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        setTextColor(Color.WHITE); setTypeface(null, if (idx == 0) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(if (idx == 0) 4 else 3) }
                    })
                    right.addView(TextView(this).apply {
                        text = if (u.room.isNotBlank()) "${u.start} · каб. ${u.room}" else u.start
                        textSize = 9.5f; maxLines = 1; setTextColor(if (idx == 0) accent else Color.parseColor("#CCFFFFFF")); setTypeface(null, Typeface.BOLD)
                    })
                }
            }
            body.addView(right)
            inner.addView(body)
        }

        frame.addView(inner)
        return frame
    }

    // ==================== TAB 0: ВИДЖЕТЫ (APPLE ГАЛЕРЕЯ + СКАНЕР + AOD) ====================

    private fun renderWidgetsTab() {
        addLargeTitle("Виджеты")

        // Живой предпросмотр активного виджета
        contentContainer.addView(buildLiveWidgetPreview())

        // Галерея готовых стилей Apple-виджетов
        addSectionHeader("СТИЛИ ВИДЖЕТОВ")
        val galleryGroup = makeGroupedCard()
        WidgetTemplate.entries.forEachIndexed { idx, tpl ->
            val selected = cfg.template == tpl
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                setOnClickListener {
                    cfg.template = tpl
                    Storage.saveConfig(this@MainActivity, cfg)
                    renderAll()
                }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this).apply {
                text = tpl.title; textSize = 15.5f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            textCol.addView(TextView(this).apply {
                text = tpl.subtitle; textSize = 12f; setTextColor(iosSecondary)
            })
            row.addView(textCol)
            row.addView(TextView(this).apply {
                text = if (selected) "✓" else "›"
                textSize = if (selected) 18f else 20f
                setTextColor(if (selected) cfg.accent.colorInt else iosSecondary)
                setTypeface(null, Typeface.BOLD)
            })
            galleryGroup.addView(row)
            if (idx < WidgetTemplate.entries.lastIndex) galleryGroup.addView(makeDivider())
        }
        contentContainer.addView(galleryGroup)

        // Быстрые действия: ИИ-сканер и Always-On Display
        addSectionHeader("БЫСТРЫЕ ДЕЙСТВИЯ")
        val actionsGroup = makeGroupedCard()
        if (isScanning) {
            actionsGroup.addView(TextView(this).apply {
                text = "Распознаю расписание по фото..."
                textSize = 14.5f; setTextColor(cfg.accent.colorInt); setPadding(dp(16), dp(14), dp(16), dp(14))
            })
        } else {
            actionsGroup.addView(makeSettingsRow("Сфоткать расписание (ИИ)", "Камера") {
                pendingScanMode = "schedule"; cameraLauncher.launch(null)
            })
            actionsGroup.addView(makeDivider())
            actionsGroup.addView(makeSettingsRow("Загрузить фото из галереи", "ИИ") {
                pendingScanMode = "schedule"; galleryScanLauncher.launch("image/*")
            })
            actionsGroup.addView(makeDivider())
            actionsGroup.addView(makeSettingsRow("Сфоткать звонки отдельно", "ИИ") {
                pendingScanMode = "bells"; cameraLauncher.launch(null)
            })
            actionsGroup.addView(makeDivider())
            actionsGroup.addView(makeToggleRow("Экран блокировки (AOD)", cfg.aodEnabled) { checked ->
                if (!checked) {
                    cfg.aodEnabled = false; Storage.saveConfig(this, cfg); AodNotificationHelper.cancel(this); renderAll()
                } else if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    cfg.aodEnabled = true; Storage.saveConfig(this, cfg); AodNotificationHelper.showOrUpdate(this); renderAll()
                }
            })
            actionsGroup.addView(makeDivider())
            actionsGroup.addView(makeToggleRow("Только уроки до 15:00", cfg.onlyBefore15) { checked ->
                cfg.onlyBefore15 = checked; Storage.saveConfig(this, cfg); renderAll()
            })
        }
        contentContainer.addView(actionsGroup)
    }

    // ==================== TAB 1: РАСПИСАНИЕ / КАБИНЕТЫ / ЗВОНКИ ====================

    private fun renderScheduleTab() {
        addLargeTitle("Расписание")

        // iOS Segmented Control: Уроки | Кабинеты | Звонки
        contentContainer.addView(makeSegmentedControl(listOf("Уроки", "Кабинеты", "Звонки"), scheduleSubTab) {
            scheduleSubTab = it; renderAll()
        })

        if (scheduleSubTab == 0) {
            // Сегмент дней Пн–Сб
            val dayNames = (1..6).map { ScheduleEngine.shortDays[it] ?: "" }
            contentContainer.addView(makeSegmentedControl(dayNames, selectedDay - 1) {
                selectedDay = it + 1; renderAll()
            })

            val lessons = ScheduleEngine.sortedLessons(schedule, selectedDay, cfg.onlyBefore15)
            addSectionHeader(ScheduleEngine.dayNames[selectedDay] ?: "")
            val group = makeGroupedCard()
            if (lessons.isEmpty()) {
                group.addView(TextView(this).apply {
                    text = "Нет уроков на этот день"; textSize = 14f; setTextColor(iosSecondary)
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                })
            } else {
                lessons.forEachIndexed { i, lesson ->
                    val room = if (lesson.room.isNotBlank()) "каб. ${lesson.room}" else ""
                    group.addView(makeSettingsRow("${i + 1}. ${lesson.subject}", "${lesson.start}–${lesson.end}  $room".trim()) {
                        showEditLessonDialog(selectedDay, lesson)
                    })
                    if (i < lessons.lastIndex) group.addView(makeDivider())
                }
            }
            contentContainer.addView(group)

            addIosPrimaryButton("Добавить урок") { showEditLessonDialog(selectedDay, null) }
        } else if (scheduleSubTab == 1) {
            addSectionHeader("КАБИНЕТЫ ПО ПРЕДМЕТАМ (НА ВСЮ НЕДЕЛЮ)")
            val map = linkedMapOf<String, String>()
            for (d in 1..6) {
                for (l in schedule.days[d].orEmpty()) {
                    val n = l.subject.trim()
                    if (n.isEmpty()) continue
                    if (!map.containsKey(n) || (map[n].isNullOrEmpty() && l.room.isNotBlank())) map[n] = l.room
                }
            }
            val group = makeGroupedCard()
            val entries = map.toSortedMap().entries.toList()
            entries.forEachIndexed { idx, (subj, room) ->
                group.addView(makeSettingsRow(subj, if (room.isBlank()) "Указать" else "каб. $room") {
                    showRoomBySubjectDialog(subj, room)
                })
                if (idx < entries.lastIndex) group.addView(makeDivider())
            }
            contentContainer.addView(group)
        } else {
            addSectionHeader("РАСПИСАНИЕ ЗВОНКОВ")
            val group = makeGroupedCard()
            schedule.bells.forEachIndexed { idx, bell ->
                group.addView(makeSettingsRow("${idx + 1}-й урок", "${bell.start} – ${bell.end}") {
                    showEditBellDialog(idx)
                })
                if (idx < schedule.bells.lastIndex) group.addView(makeDivider())
            }
            contentContainer.addView(group)
            addIosPrimaryButton("Добавить звонок") {
                schedule.bells.add(BellSlot("16:00", "16:45"))
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
        }
    }

    // ==================== TAB 2: ПРОГРАММНЫЙ КОД ВИДЖЕТА (КАК В SCRIPTABLE) ====================

    private fun renderCodeTab() {
        addLargeTitle("Код виджета")

        addSectionHeader("ГОТОВЫЕ ПРИМЕРЫ (ПРЕСЕТЫ)")
        val presetsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        val presetsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = listOf(
            "Apple Liquid Glass" to """{"template":"glass","background":"clear","accentColor":"white","glowLevel":"soft","cornerRadius":26,"dimStrength":110,"onlyBefore15":false}""",
            "TikTok Ring Neon" to """{"template":"ring","background":"dark","accentColor":"blue","glowLevel":"medium","cornerRadius":24,"dimStrength":125,"onlyBefore15":false}""",
            "Cathedral Crimson" to """{"template":"photo_aesthetic","background":"photo","accentColor":"red","glowLevel":"medium","cornerRadius":24,"dimStrength":135,"onlyBefore15":false}""",
            "Cyber Pink Glass" to """{"template":"glass","background":"dark","accentColor":"pink","glowLevel":"strong","cornerRadius":24,"dimStrength":125,"onlyBefore15":false}"""
        )
        presets.forEach { (title, json) ->
            presetsRow.addView(makePill(title, active = false) {
                if (cfg.applyEditableCodeJson(json)) {
                    Storage.saveConfig(this, cfg)
                    toast("Применён пресет «$title»")
                    renderAll()
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            })
        }
        presetsScroll.addView(presetsRow)
        contentContainer.addView(presetsScroll)

        // Живой редактор JSON-кода виджета
        addSectionHeader("КОНФИГУРАЦИЯ ВИДЖЕТА (JSON)")
        val codeCard = makeGroupedCard()
        val codeEditor = EditText(this).apply {
            setText(cfg.toEditableCodeJson())
            typeface = Typeface.MONOSPACE
            textSize = 12.5f
            setTextColor(Color.parseColor("#E5E5EA"))
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            minLines = 9
            gravity = Gravity.TOP or Gravity.START
        }
        codeCard.addView(codeEditor)
        contentContainer.addView(codeCard)

        addIosPrimaryButton("Применить код к виджету") {
            val raw = codeEditor.text.toString()
            if (cfg.applyEditableCodeJson(raw)) {
                Storage.saveConfig(this, cfg)
                toast("Код применён — виджет обновлён")
                renderAll()
            } else {
                toast("Ошибка синтаксиса JSON")
            }
        }

        addSectionHeader("ОБМЕН С ДРУЗЬЯМИ")
        val shareGroup = makeGroupedCard()
        shareGroup.addView(makeSettingsRow("Копировать код виджета (JSON)", "Буфер") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("GlassSchedule Code", codeEditor.text.toString()))
            toast("Код скопирован")
        })
        shareGroup.addView(makeDivider())
        shareGroup.addView(makeSettingsRow("Отправить всё (Код + Расписание)", "GLASS1") {
            shareText(ScheduleEngine.encodeShareCode(cfg.userName, schedule, cfg, includeDesign = true))
        })
        shareGroup.addView(makeDivider())
        shareGroup.addView(makeSettingsRow("Импортировать код от друга", "Вставить") {
            showImportDialog()
        })
        contentContainer.addView(shareGroup)
    }

    // ==================== TAB 3: НАСТРОЙКИ (APPLE SETTINGS STYLE) ====================

    private fun renderSettingsTab() {
        addLargeTitle("Настройки")

        // Профиль
        addSectionHeader("ПРОФИЛЬ")
        val profGroup = makeGroupedCard()
        val pName = cfg.userName.ifBlank { "Не указано" }
        val pClass = cfg.userClass.ifBlank { "Указать класс" }
        profGroup.addView(makeSettingsRow(pName, pClass) { showProfileDialog() })
        contentContainer.addView(profGroup)

        // Внешний вид
        addSectionHeader("ОФОРМЛЕНИЕ И GLOW")
        val styleGroup = makeGroupedCard()
        val styleMap = mapOf("photo" to "Фото", "dark" to "Тёмный", "clear" to "Liquid Glass")
        styleGroup.addView(makeSettingsRow("Фон виджета", styleMap[cfg.style] ?: "Тёмный") {
            val items = arrayOf("Своё размытое фото", "Тёмное стекло", "Liquid Glass (прозрачный)")
            val keys = arrayOf("photo", "dark", "clear")
            AlertDialog.Builder(this).setTitle("Фон виджета").setItems(items) { _, i ->
                cfg.style = keys[i]; Storage.saveConfig(this, cfg); renderAll()
            }.show()
        })
        styleGroup.addView(makeDivider())
        styleGroup.addView(makeSettingsRow("Выбрать размытое фото", "Галерея") {
            bgPhotoLauncher.launch("image/*")
        })
        styleGroup.addView(makeDivider())

        // Цветные кружочки Glow внутри карточки
        val colorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        colorBox.addView(TextView(this).apply {
            text = "Цвет акцента — ${cfg.accent.title}"; textSize = 14f; setTextColor(Color.WHITE)
        })
        val colorScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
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
        colorBox.addView(colorScroll)
        styleGroup.addView(colorBox)
        styleGroup.addView(makeDivider())

        val glowBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        glowBox.addView(TextView(this).apply {
            text = "Уровень свечения (Glow)"; textSize = 14f; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        })
        val glowIdx = GlowLevel.entries.indexOf(cfg.glowLevel).coerceAtLeast(0)
        glowBox.addView(makeSegmentedControl(GlowLevel.entries.map { it.title }, glowIdx, bottomMarginDp = 0) { i ->
            cfg.glowLevel = GlowLevel.entries[i]; Storage.saveConfig(this, cfg); renderAll()
        })
        styleGroup.addView(glowBox)
        contentContainer.addView(styleGroup)

        // Gemini API
        addSectionHeader("ИИ-СКАНЕР (GEMINI API)")
        val apiGroup = makeGroupedCard()
        apiGroup.addView(makeSettingsRow("Личный API-ключ", if (cfg.apiKey.isBlank()) "Не задан" else "Настроен") {
            showApiKeyDialog()
        })
        apiGroup.addView(makeDivider())
        apiGroup.addView(makeSettingsRow("Проверить подключение", "Тест") {
            lifecycleScope.launch {
                val (_, msg) = GeminiScanner.testKey(cfg.apiKey)
                toast(msg)
            }
        })
        apiGroup.addView(makeDivider())
        apiGroup.addView(makeSettingsRow("Получить бесплатный ключ", "AI Studio") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        })
        contentContainer.addView(apiGroup)
    }

    // ==================== ДИАЛОГИ ====================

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
        AlertDialog.Builder(this).setTitle(subject).setMessage("Применится ко всем урокам этого предмета за неделю:").setView(et)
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

    private fun showApiKeyDialog() {
        val et = EditText(this).apply {
            hint = "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(cfg.apiKey)
        }
        AlertDialog.Builder(this).setTitle("Личный API-ключ Gemini").setMessage("Хранится только локально на твоём телефоне.").setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                cfg.apiKey = et.text.toString().trim(); Storage.saveConfig(this, cfg); renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun showImportDialog() {
        val et = EditText(this).apply { hint = "Вставь код GLASS1:... или JSON" }
        AlertDialog.Builder(this).setTitle("Импорт кода").setView(et)
            .setPositiveButton("Применить") { _, _ ->
                val raw = et.text.toString().trim()
                if (raw.startsWith("{") && cfg.applyEditableCodeJson(raw)) {
                    Storage.saveConfig(this, cfg); toast("JSON-тема применена"); renderAll(); return@setPositiveButton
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
                Storage.saveConfig(this, cfg)
                toast("Пресет применён")
                renderAll()
            }.setNegativeButton("Отмена", null).show()
    }

    // ==================== APPLE iOS UI COMPONENTS ====================

    private fun addLargeTitle(text: String) {
        contentContainer.addView(TextView(this).apply {
            this.text = text
            textSize = 30f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            letterSpacing = -0.02f
            setPadding(dp(2), 0, 0, dp(14))
        })
    }

    private fun addSectionHeader(text: String) {
        contentContainer.addView(TextView(this).apply {
            this.text = text.uppercase()
            textSize = 11.5f
            setTextColor(iosSecondary)
            letterSpacing = 0.05f
            setPadding(dp(12), dp(6), dp(12), dp(6))
        })
    }

    private fun makeGroupedCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(iosCard, 16f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
    }

    private fun makeDivider(): View {
        return View(this).apply {
            setBackgroundColor(iosSeparator)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = dp(16)
            }
        }
    }

    private fun makeSettingsRow(title: String, value: String, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(14), dp(13))
            setOnClickListener { onClick() }
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 15f; setTextColor(Color.WHITE)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (value.isNotBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = value; textSize = 14f; setTextColor(iosSecondary)
                    setPadding(dp(8), 0, dp(6), 0)
                })
            }
            addView(TextView(this@MainActivity).apply {
                text = "›"; textSize = 19f; setTextColor(Color.parseColor("#5A5A5E"))
            })
        }
    }

    private fun makeToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(14), dp(10))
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

    private fun makeSegmentedControl(items: List<String>, selectedIndex: Int, bottomMarginDp: Int = 12, onSelect: (Int) -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(iosCard, 12f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(bottomMarginDp) }

            items.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                addView(TextView(this@MainActivity).apply {
                    text = label; textSize = 12.5f; gravity = Gravity.CENTER
                    setTextColor(if (selected) Color.WHITE else iosSecondary)
                    if (selected) setTypeface(null, Typeface.BOLD)
                    background = if (selected) roundedBg(iosCardElevated, 9f, Color.parseColor("#24FFFFFF")) else null
                    setPadding(dp(4), dp(7), dp(4), dp(7))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener { onSelect(idx) }
                })
            }
        }
    }

    private fun makePill(text: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text; textSize = 12f; setTextColor(Color.WHITE)
            if (active) setTypeface(null, Typeface.BOLD)
            background = roundedBg(
                if (active) withAlpha(cfg.accent.colorInt, 70) else iosCard,
                99f,
                if (active) cfg.accent.colorInt else iosSeparator
            )
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { onClick() }
        }
    }

    private fun addIosPrimaryButton(text: String, onClick: () -> Unit) {
        contentContainer.addView(TextView(this).apply {
            this.text = text
            textSize = 15.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(if (cfg.accent == AccentPreset.WHITE) iosBlue else cfg.accent.colorInt, 14f)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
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

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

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
