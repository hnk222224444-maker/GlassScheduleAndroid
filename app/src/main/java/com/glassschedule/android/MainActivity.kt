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
import android.widget.Button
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

class MainActivity : AppCompatActivity() {

    private lateinit var contentContainer: LinearLayout
    private lateinit var tabBarContainer: LinearLayout

    private lateinit var schedule: ScheduleData
    private lateinit var cfg: AppConfig
    private var activeTab = 0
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
                toast("Размытое фото установлено на фон! ✅")
                renderAll()
            }
        }
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            cfg.aodEnabled = true
            Storage.saveConfig(this, cfg)
            AodNotificationHelper.showOrUpdate(this)
            toast("Закреплено на экране блокировки (AOD) ✅")
            renderAll()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        schedule = Storage.loadSchedule(this)
        cfg = Storage.loadConfig(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0A0F"))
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
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        // Современная плавающая стеклянная панель вкладок
        val navWrapper = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0A0F"))
            setPadding(dp(12), dp(6), dp(12), dp(14))
        }
        tabBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.parseColor("#161620"), 22f, Color.parseColor("#26FFFFFF"))
            setPadding(dp(6), dp(6), dp(6), dp(6))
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
            0 -> renderHomeTab()
            1 -> renderScheduleTab()
            2 -> renderRoomsAndBellsTab()
            3 -> renderSettingsTab()
        }
    }

    private fun renderTabBar() {
        tabBarContainer.removeAllViews()
        val tabs = listOf(
            "✨" to "Главная",
            "📅" to "Уроки",
            "🚪" to "Кабинеты",
            "⚙️" to "Настройки"
        )
        val accent = cfg.accent.colorInt
        tabs.forEachIndexed { idx, (icon, label) ->
            val selected = idx == activeTab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(7), dp(4), dp(7))
                background = if (selected) {
                    roundedBg(withAlpha(accent, 48), 16f, withAlpha(accent, 140))
                } else {
                    null
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    renderAll()
                }
            }
            item.addView(TextView(this).apply {
                text = icon
                textSize = 15f
                gravity = Gravity.CENTER
            })
            item.addView(TextView(this).apply {
                text = label
                textSize = 10.5f
                gravity = Gravity.CENTER
                setTextColor(if (selected) Color.WHITE else Color.parseColor("#8CFFFFFF"))
                if (selected) setTypeface(null, Typeface.BOLD)
            })
            tabBarContainer.addView(item)
        }
    }

    // ==================== ЖИВОЕ ГРАФИЧЕСКОЕ ПРЕВЬЮ ВИДЖЕТА ====================

    private fun buildLiveWidgetPreview(): View {
        val accent = cfg.accent.colorInt
        val state = ScheduleEngine.computeState(schedule, cfg)
        val bgBmp = ScheduleWidgetProvider.renderWidgetBackground(this, cfg)

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(174)
            ).apply { bottomMargin = dp(14) }
        }

        // Настоящий фон виджета (размытое фото / тёмное стекло / Glow)
        val bgView = ImageView(this).apply {
            setImageBitmap(bgBmp)
            scaleType = ImageView.ScaleType.FIT_XY
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        frame.addView(bgView)

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        if (previewFullSchedule) {
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(makeChip("← Назад", active = true) {
                previewFullSchedule = false
                renderAll()
            })
            val dayName = state?.dateLabel ?: "Расписание"
            top.addView(TextView(this).apply {
                text = "  $dayName"
                textSize = 11f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val listBox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = roundedBg(Color.parseColor("#55000000"), 14f, Color.parseColor("#35FFFFFF"))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply { topMargin = dp(8) }
            }
            val todayNum = ScheduleEngine.weekdayNum(java.util.Calendar.getInstance())
            val lessons = ScheduleEngine.sortedLessons(schedule, todayNum, cfg.onlyBefore15)
            val leftTxt = lessons.take(4).mapIndexed { i, l ->
                "${i + 1}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
            }.joinToString("\n").ifEmpty { "Уроков нет" }
            val rightTxt = lessons.drop(4).take(4).mapIndexed { i, l ->
                "${i + 5}. ${l.subject}${if (l.room.isNotBlank()) " (${l.room})" else ""}"
            }.joinToString("\n")

            listBox.addView(TextView(this).apply {
                text = leftTxt
                textSize = 10.5f
                setTextColor(Color.WHITE)
                setLineSpacing(dp(3).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            listBox.addView(TextView(this).apply {
                text = rightTxt
                textSize = 10.5f
                setTextColor(Color.WHITE)
                setLineSpacing(dp(3).toFloat(), 1f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
            inner.addView(listBox)
        } else if (state != null) {
            // Верхняя строка: статус + дата
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(this).apply {
                text = state.header
                textSize = 10.5f
                setTextColor(accent)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(TextView(this).apply {
                text = state.dateLabel
                textSize = 10f
                setTextColor(Color.parseColor("#E6FFFFFF"))
                setTypeface(null, Typeface.BOLD)
            })
            inner.addView(top)

            val body = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply { topMargin = dp(6) }
            }

            // Левая часть
            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setPadding(0, 0, dp(8), 0)
            }
            val subjRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            subjRow.addView(TextView(this).apply {
                text = ScheduleEngine.emojiForSubject(state.lesson.subject)
                textSize = 17f
                gravity = Gravity.CENTER
                background = roundedBg(withAlpha(accent, 55), 10f, withAlpha(accent, 180))
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            })
            val subjMeta = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }
            subjMeta.addView(TextView(this).apply {
                text = state.lesson.subject.uppercase()
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
            })
            if (state.lesson.room.isNotBlank()) {
                subjMeta.addView(TextView(this).apply {
                    text = "каб. ${state.lesson.room}"
                    textSize = 9.5f
                    setTextColor(Color.WHITE)
                    setTypeface(null, Typeface.BOLD)
                    background = roundedBg(withAlpha(accent, 65), 99f, withAlpha(accent, 170))
                    setPadding(dp(6), dp(1), dp(6), dp(1))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
            }
            subjRow.addView(subjMeta)
            left.addView(subjRow)

            left.addView(TextView(this).apply {
                text = state.timeDisplay
                textSize = 22f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            })
            left.addView(TextView(this).apply {
                text = state.fallbackSubtitle
                textSize = 11.5f
                setTextColor(accent)
                setTypeface(null, Typeface.BOLD)
            })
            val dots = buildString {
                for (i in 0 until state.totalCount.coerceAtMost(9)) {
                    append(if (i == state.activeIndex) "● " else if (i < state.activeIndex) "◉ " else "○ ")
                }
            }.trim()
            left.addView(TextView(this).apply {
                text = dots
                textSize = 11f
                setTextColor(accent)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            })
            body.addView(left)

            // Правая интерактивная карточка «ПОТОМ» (тап раскрывает всё расписание прямо в превью!)
            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(Color.parseColor("#5C000000"), 14f, withAlpha(accent, 115))
                setPadding(dp(9), dp(8), dp(9), dp(8))
                layoutParams = LinearLayout.LayoutParams(dp(124), LinearLayout.LayoutParams.MATCH_PARENT)
                setOnClickListener {
                    previewFullSchedule = true
                    renderAll()
                }
            }
            right.addView(TextView(this).apply {
                text = "ПОТОМ  ☰"
                textSize = 9.5f
                setTextColor(Color.parseColor("#E0FFFFFF"))
                setTypeface(null, Typeface.BOLD)
            })
            if (state.upcoming.isEmpty()) {
                right.addView(TextView(this).apply {
                    text = "Последний урок на сегодня"
                    textSize = 10.5f
                    setTextColor(Color.parseColor("#D9FFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                })
            } else {
                state.upcoming.take(3).forEachIndexed { idx, u ->
                    right.addView(TextView(this).apply {
                        text = if (idx == 0) "▎${u.subject}" else u.subject
                        textSize = if (idx == 0) 11f else 10f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setTextColor(Color.WHITE)
                        setTypeface(null, if (idx == 0) Typeface.BOLD else Typeface.NORMAL)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(if (idx == 0) 4 else 3) }
                    })
                    right.addView(TextView(this).apply {
                        text = if (u.room.isNotBlank()) "${u.start} · каб. ${u.room}" else u.start
                        textSize = 9.5f
                        maxLines = 1
                        setTextColor(if (idx == 0) accent else Color.parseColor("#CCFFFFFF"))
                        setTypeface(null, Typeface.BOLD)
                    })
                }
            }
            body.addView(right)
            inner.addView(body)
        }

        frame.addView(inner)
        return frame
    }

    // ==================== TAB 0: ГЛАВНАЯ ====================

    private fun renderHomeTab() {
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        headerRow.addView(TextView(this).apply {
            text = "GlassSchedule"
            textSize = 25f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (cfg.userName.isNotBlank()) {
            headerRow.addView(TextView(this).apply {
                text = "${cfg.userName}${if (cfg.userClass.isNotBlank()) " · ${cfg.userClass}" else ""}"
                textSize = 11.5f
                setTextColor(Color.WHITE)
                background = roundedBg(withAlpha(cfg.accent.colorInt, 45), 99f, withAlpha(cfg.accent.colorInt, 140))
                setPadding(dp(10), dp(4), dp(10), dp(4))
            })
        }
        contentContainer.addView(headerRow)

        // Живой предпросмотр самого виджета (с фото, Glow и кликабельной карточкой ПОТОМ!)
        contentContainer.addView(buildLiveWidgetPreview())

        // Кнопка Always-On Display / Экран блокировки
        addActionButton(
            if (cfg.aodEnabled) "⏹ Убрать с экрана блокировки (AOD)" else "🌙 Закрепить на экране блокировки (AOD)",
            accent = true
        ) {
            if (cfg.aodEnabled) {
                cfg.aodEnabled = false
                Storage.saveConfig(this, cfg)
                AodNotificationHelper.cancel(this)
                toast("Убрано с экрана блокировки")
                renderAll()
            } else {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    cfg.aodEnabled = true
                    Storage.saveConfig(this, cfg)
                    AodNotificationHelper.showOrUpdate(this)
                    toast("Закреплено на экране блокировки (AOD) ✅")
                    renderAll()
                }
            }
        }

        // ИИ-сканер расписания по фото (2 кнопки в ряд + звонки)
        val scanCard = makeCard()
        scanCard.addView(makeLabel("📸 ИИ-сканер расписания (Gemini)", 14.5f, Color.WHITE, bold = true))
        if (isScanning) {
            scanCard.addView(makeLabel("Распознаю расписание по фото, подожди 3–5 сек...", 13f, cfg.accent.colorInt, topMargin = 8))
        } else {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }
            val bCam = makeGridButton("📷 Сфоткать") {
                pendingScanMode = "schedule"
                cameraLauncher.launch(null)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
            }
            val bGal = makeGridButton("🖼 Из галереи") {
                pendingScanMode = "schedule"
                galleryScanLauncher.launch("image/*")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            }
            row.addView(bCam)
            row.addView(bGal)
            scanCard.addView(row)

            scanCard.addView(makeButton("⏰ Сфоткать звонки отдельно") {
                pendingScanMode = "bells"
                cameraLauncher.launch(null)
            })
        }
        contentContainer.addView(scanCard)

        // Быстрый фильтр до 15:00
        val filterCard = makeCard()
        val sw = Switch(this).apply {
            text = "Только уроки до 15:00 (скрыть внеурочки)"
            textSize = 13.5f
            setTextColor(Color.WHITE)
            isChecked = cfg.onlyBefore15
            setOnCheckedChangeListener { _, checked ->
                cfg.onlyBefore15 = checked
                Storage.saveConfig(this@MainActivity, cfg)
                renderAll()
            }
        }
        filterCard.addView(sw)
        contentContainer.addView(filterCard)
    }

    // ==================== TAB 1: ИТОГОВОЕ РАСПИСАНИЕ + РЕДАКТОР ====================

    private fun renderScheduleTab() {
        addTitle(if (cfg.onlyBefore15) "Расписание (до 15:00)" else "Итоговое расписание")

        val dayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        for (d in 1..6) {
            val active = d == selectedDay
            val b = Button(this).apply {
                text = ScheduleEngine.shortDays[d]
                textSize = 11.5f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = roundedBg(
                    if (active) cfg.accent.colorInt else Color.parseColor("#181822"),
                    12f,
                    if (active) cfg.accent.colorInt else Color.parseColor("#24FFFFFF")
                )
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    marginEnd = if (d < 6) dp(5) else 0
                }
                setOnClickListener {
                    selectedDay = d
                    renderAll()
                }
            }
            dayRow.addView(b)
        }
        contentContainer.addView(dayRow)

        val lessons = ScheduleEngine.sortedLessons(schedule, selectedDay, cfg.onlyBefore15)
        if (lessons.isEmpty()) {
            val emptyCard = makeCard()
            emptyCard.addView(makeLabel("На ${ScheduleEngine.dayNames[selectedDay]} уроков нет.", 13.5f, Color.parseColor("#AAFFFFFF")))
            contentContainer.addView(emptyCard)
        } else {
            lessons.forEachIndexed { i, lesson ->
                val card = makeCard()
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(TextView(this).apply {
                    text = ScheduleEngine.emojiForSubject(lesson.subject)
                    textSize = 18f
                    gravity = Gravity.CENTER
                    background = roundedBg(withAlpha(cfg.accent.colorInt, 38), 10f)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) }
                })
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(makeLabel("${i + 1}. ${lesson.subject}", 14.5f, Color.WHITE, bold = true))
                col.addView(makeLabel("${lesson.start} – ${lesson.end}", 12f, Color.parseColor("#99FFFFFF"), topMargin = 2))
                row.addView(col)

                if (lesson.room.isNotBlank()) {
                    row.addView(TextView(this).apply {
                        text = "каб. ${lesson.room}"
                        textSize = 11f
                        setTextColor(Color.WHITE)
                        setTypeface(null, Typeface.BOLD)
                        background = roundedBg(withAlpha(cfg.accent.colorInt, 50), 99f, withAlpha(cfg.accent.colorInt, 150))
                        setPadding(dp(9), dp(4), dp(9), dp(4))
                    })
                }
                card.addView(row)
                card.setOnClickListener { showEditLessonDialog(selectedDay, lesson) }
                contentContainer.addView(card)
            }
        }

        addActionButton("+ Добавить урок (${ScheduleEngine.shortDays[selectedDay]})", accent = true) {
            showEditLessonDialog(selectedDay, null)
        }
    }

    // ==================== TAB 2: КАБИНЕТЫ И ЗВОНКИ ====================

    private fun renderRoomsAndBellsTab() {
        addTitle("Кабинеты и звонки")

        val roomCard = makeCard()
        roomCard.addView(makeLabel("🚪 Кабинеты по предметам (на всю неделю)", 14.5f, Color.WHITE, bold = true))
        val map = linkedMapOf<String, String>()
        for (d in 1..6) {
            for (l in schedule.days[d].orEmpty()) {
                val n = l.subject.trim()
                if (n.isEmpty()) continue
                if (!map.containsKey(n) || (map[n].isNullOrEmpty() && l.room.isNotBlank())) {
                    map[n] = l.room
                }
            }
        }
        for ((subj, room) in map.toSortedMap()) {
            roomCard.addView(makeButton("$subj   —   ${if (room.isBlank()) "указать каб." else "каб. $room"}") {
                showRoomBySubjectDialog(subj, room)
            })
        }
        contentContainer.addView(roomCard)

        val bellsCard = makeCard()
        bellsCard.addView(makeLabel("⏰ Расписание звонков (нажми, чтобы изменить)", 14.5f, Color.WHITE, bold = true))
        schedule.bells.forEachIndexed { idx, bell ->
            bellsCard.addView(makeButton("${idx + 1}-й урок:   ${bell.start} – ${bell.end}") {
                showEditBellDialog(idx)
            })
        }
        bellsCard.addView(makeButton("+ Добавить звонок") {
            schedule.bells.add(BellSlot("16:00", "16:45"))
            Storage.saveSchedule(this, schedule)
            renderAll()
        })
        contentContainer.addView(bellsCard)
    }

    // ==================== TAB 3: НАСТРОЙКИ, ФОН, ЦВЕТНЫЕ КРУЖОЧКИ GLOW, API, ОБМЕН ====================

    private fun renderSettingsTab() {
        addTitle("Настройки")

        // 1. Дизайн, размытое фото, стиль и цветные кружочки Glow
        val designCard = makeCard()
        designCard.addView(makeLabel("🎨 Стиль фона виджета", 14.5f, Color.WHITE, bold = true))

        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val styles = listOf("photo" to "🌌 Фото", "dark" to "🌑 Тёмный", "clear" to "🫧 Glass")
        styles.forEach { (key, label) ->
            styleRow.addView(makeChip(label, active = cfg.style == key) {
                cfg.style = key
                Storage.saveConfig(this, cfg)
                renderAll()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            })
        }
        designCard.addView(styleRow)
        designCard.addView(makeButton("🖼 Выбрать своё размытое фото из галереи") { bgPhotoLauncher.launch("image/*") })

        // Цветные кружочки Glow (тап сразу перекрашивает всё!)
        designCard.addView(makeLabel("🌈 Цвет Glow (${cfg.accent.title})", 13.5f, Color.WHITE, bold = true, topMargin = 14))
        val colorScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (preset in AccentPreset.entries) {
            val selected = preset == cfg.accent
            val dot = View(this).apply {
                background = roundedBg(
                    preset.colorInt,
                    99f,
                    if (selected) Color.WHITE else Color.parseColor("#33FFFFFF")
                ).apply {
                    if (selected) setStroke(dp(3), Color.WHITE)
                }
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
                setOnClickListener {
                    cfg.accent = preset
                    Storage.saveConfig(this@MainActivity, cfg)
                    renderAll()
                }
            }
            colorRow.addView(dot)
        }
        colorScroll.addView(colorRow)
        designCard.addView(colorScroll)

        // Сегментный переключатель уровня Glow
        designCard.addView(makeLabel("✨ Уровень Glow", 13.5f, Color.WHITE, bold = true, topMargin = 14))
        val glowRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        for (lvl in GlowLevel.entries) {
            glowRow.addView(makeChip(lvl.title, active = cfg.glowLevel == lvl) {
                cfg.glowLevel = lvl
                Storage.saveConfig(this, cfg)
                renderAll()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) }
            })
        }
        designCard.addView(glowRow)
        contentContainer.addView(designCard)

        // 2. Профиль ученика
        val profCard = makeCard()
        val profTitle = if (cfg.userName.isBlank()) "👤 Профиль (не указан)" else "👤 ${cfg.userName} · ${cfg.userClass}"
        profCard.addView(makeLabel(profTitle, 14.5f, Color.WHITE, bold = true))
        profCard.addView(makeButton("Настроить имя и класс") { showProfileDialog() })
        contentContainer.addView(profCard)

        // 3. Свой бесплатный API-ключ Gemini
        val apiCard = makeCard()
        val keyStatus = if (cfg.apiKey.isBlank()) "не задан" else "настроен ✅"
        apiCard.addView(makeLabel("🔑 Свой API-ключ Gemini ($keyStatus)", 14.5f, Color.WHITE, bold = true))
        apiCard.addView(makeButton("Ввести / изменить API-ключ") { showApiKeyDialog() })
        apiCard.addView(makeButton("Проверить подключение API") {
            lifecycleScope.launch {
                val (_, msg) = GeminiScanner.testKey(cfg.apiKey)
                toast(msg)
            }
        })
        apiCard.addView(makeButton("🌐 Получить бесплатно (Google AI Studio)") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        })
        contentContainer.addView(apiCard)

        // 4. Поделиться с другом (GLASS1:...)
        val shareCard = makeCard()
        shareCard.addView(makeLabel("📤 Поделиться виджетом и расписанием", 14.5f, Color.WHITE, bold = true))
        shareCard.addView(makeButton("Отправить всё (Дизайн + Расписание)") {
            val code = ScheduleEngine.encodeShareCode(cfg.userName, schedule, cfg, includeDesign = true)
            shareText(code)
        })
        shareCard.addView(makeButton("Отправить только дизайн виджета") {
            val code = ScheduleEngine.encodeShareCode(cfg.userName, null, cfg, includeDesign = true)
            shareText(code)
        })
        shareCard.addView(makeButton("📥 Импортировать код GLASS1 от друга") { showImportDialog() })
        contentContainer.addView(shareCard)
    }

    // ==================== ДИАЛОГИ ====================

    private fun showEditLessonDialog(day: Int, existing: Lesson?) {
        val list = schedule.days.getOrPut(day) { mutableListOf() }
        val defaultBell = schedule.bells.getOrNull(list.size) ?: BellSlot("08:30", "09:15")

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val etSubj = EditText(this).apply { hint = "Предмет (например, Алгебра)"; setText(existing?.subject ?: "") }
        val etRoom = EditText(this).apply { hint = "Кабинет (например, 401)"; setText(existing?.room ?: "") }
        val etStart = EditText(this).apply { hint = "Начало (08:30)"; setText(existing?.start ?: defaultBell.start) }
        val etEnd = EditText(this).apply { hint = "Конец (09:15)"; setText(existing?.end ?: defaultBell.end) }
        layout.addView(etSubj); layout.addView(etRoom); layout.addView(etStart); layout.addView(etEnd)

        val builder = AlertDialog.Builder(this)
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
            builder.setNeutralButton("Удалить") { _, _ ->
                list.removeAll { it.id == existing.id }
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
        }
        builder.show()
    }

    private fun showRoomBySubjectDialog(subject: String, currentRoom: String) {
        val et = EditText(this).apply { hint = "Номер кабинета"; setText(currentRoom) }
        AlertDialog.Builder(this)
            .setTitle(subject)
            .setMessage("Кабинет проставится у всех уроков этого предмета за неделю:")
            .setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                val r = et.text.toString().trim()
                for (d in 1..6) {
                    for (l in schedule.days[d].orEmpty()) {
                        if (l.subject.trim() == subject) l.room = r
                    }
                }
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showEditBellDialog(index: Int) {
        val bell = schedule.bells[index]
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val etStart = EditText(this).apply { hint = "Начало (08:30)"; setText(bell.start) }
        val etEnd = EditText(this).apply { hint = "Конец (09:15)"; setText(bell.end) }
        layout.addView(etStart); layout.addView(etEnd)

        AlertDialog.Builder(this)
            .setTitle("Звонок ${index + 1}-го урока")
            .setMessage("Применится ко всем дням недели:")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val s = ScheduleEngine.normalizeTime(etStart.text.toString())
                val e = ScheduleEngine.normalizeTime(etEnd.text.toString())
                if (s == null || e == null) {
                    toast("Неверный формат (нужно ЧЧ:ММ)")
                    return@setPositiveButton
                }
                bell.start = s; bell.end = e
                for (d in 1..6) {
                    val arr = schedule.days[d] ?: continue
                    if (index < arr.size) {
                        arr[index].start = s
                        arr[index].end = e
                    }
                }
                Storage.saveSchedule(this, schedule)
                renderAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showProfileDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val etName = EditText(this).apply { hint = "Имя (например, Макс)"; setText(cfg.userName) }
        val etClass = EditText(this).apply { hint = "Класс (например, 9Б)"; setText(cfg.userClass) }
        layout.addView(etName); layout.addView(etClass)

        AlertDialog.Builder(this)
            .setTitle("Твой профиль")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                cfg.userName = etName.text.toString().trim()
                cfg.userClass = etClass.text.toString().trim()
                Storage.saveConfig(this, cfg)
                renderAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showApiKeyDialog() {
        val et = EditText(this).apply {
            hint = "AIza..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(cfg.apiKey)
        }
        AlertDialog.Builder(this)
            .setTitle("Свой API-ключ Gemini")
            .setMessage("Хранится только на твоём телефоне. Нужен для сканирования фото.")
            .setView(et)
            .setPositiveButton("Сохранить") { _, _ ->
                cfg.apiKey = et.text.toString().trim()
                Storage.saveConfig(this, cfg)
                renderAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showImportDialog() {
        val et = EditText(this).apply { hint = "Вставь код GLASS1:..." }
        AlertDialog.Builder(this)
            .setTitle("Импорт от друга")
            .setView(et)
            .setPositiveButton("Применить") { _, _ ->
                val obj = ScheduleEngine.decodeShareCode(et.text.toString())
                if (obj == null) {
                    toast("Не удалось прочитать код ❌")
                    return@setPositiveButton
                }
                obj.optJSONObject("schedule")?.let {
                    schedule = ScheduleData.fromJson(it)
                    Storage.saveSchedule(this, schedule)
                }
                if (obj.has("style")) cfg.style = obj.optString("style", cfg.style)
                if (obj.has("accent")) cfg.accent = AccentPreset.fromKey(obj.optString("accent"))
                if (obj.has("glow")) cfg.glowLevel = GlowLevel.fromKey(obj.optString("glow"))
                if (obj.has("onlyBefore15")) cfg.onlyBefore15 = obj.optBoolean("onlyBefore15")
                Storage.saveConfig(this, cfg)
                toast("Пресет от «${obj.optString("author", "Друга")}» применён! ✅")
                renderAll()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ==================== ХЕЛПЕРЫ ====================

    private fun runGeminiScan(bmp: Bitmap, mode: String) {
        isScanning = true
        renderAll()
        lifecycleScope.launch {
            try {
                val updated = GeminiScanner.scanPhoto(bmp, cfg.apiKey, mode, schedule)
                schedule = updated
                Storage.saveSchedule(this@MainActivity, schedule)
                val total = schedule.days.values.sumOf { it.size }
                toast("Готово! Распознано уроков: $total ✅")
            } catch (e: Exception) {
                toast("Ошибка: ${e.message}")
            } finally {
                isScanning = false
                renderAll()
            }
        }
    }

    private fun shareText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("GlassSchedule", text))
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Поделиться с другом"))
    }

    private fun decodeUri(uri: Uri): Bitmap? {
        return try {
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun addTitle(text: String) {
        contentContainer.addView(makeLabel(text, 24f, Color.WHITE, bold = true).apply {
            setPadding(0, 0, 0, dp(12))
        })
    }

    private fun makeCard(borderColor: Int = Color.parseColor("#22FFFFFF")): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#14141D"), 20f, borderColor)
            setPadding(dp(15), dp(14), dp(15), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun makeLabel(text: String, sizeSp: Float, color: Int, bold: Boolean = false, topMargin: Int = 0): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { this.topMargin = dp(topMargin) }
        }
    }

    private fun makeChip(text: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            if (active) setTypeface(null, Typeface.BOLD)
            background = roundedBg(
                if (active) withAlpha(cfg.accent.colorInt, 65) else Color.parseColor("#1D1D28"),
                12f,
                if (active) cfg.accent.colorInt else Color.parseColor("#26FFFFFF")
            )
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { onClick() }
        }
    }

    private fun makeGridButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedBg(Color.parseColor("#1F1F2B"), 13f, Color.parseColor("#26FFFFFF"))
            setOnClickListener { onClick() }
        }
    }

    private fun makeButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = roundedBg(Color.parseColor("#1C1C27"), 13f, Color.parseColor("#1EFFFFFF"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }
    }

    private fun addActionButton(text: String, accent: Boolean = false, onClick: () -> Unit) {
        val btn = Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13.5f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            val fill = if (accent) withAlpha(cfg.accent.colorInt, 62) else Color.parseColor("#1E1E28")
            val stroke = if (accent) cfg.accent.colorInt else Color.parseColor("#2AFFFFFF")
            background = roundedBg(fill, 15f, stroke)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { onClick() }
        }
        contentContainer.addView(btn)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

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
