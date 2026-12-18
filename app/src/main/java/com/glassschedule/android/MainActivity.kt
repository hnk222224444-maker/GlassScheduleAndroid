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
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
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
    private lateinit var tabButtons: List<Button>

    private lateinit var schedule: ScheduleData
    private lateinit var cfg: AppConfig
    private var activeTab = 0
    private var selectedDay = 1
    private var isScanning = false
    private var pendingScanMode = "schedule"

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
                renderTab()
            }
        }
    }

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            cfg.aodEnabled = true
            Storage.saveConfig(this, cfg)
            AodNotificationHelper.showOrUpdate(this)
            toast("Закреплено на экране блокировки (AOD) ✅")
            renderTab()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        schedule = Storage.loadSchedule(this)
        cfg = Storage.loadConfig(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0B10"))
        }

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        // Нижняя панель из 4 вкладок
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#13131A"))
            setPadding(dp(6), dp(8), dp(6), dp(12))
        }
        val labels = listOf("✨ Главная", "📅 Уроки", "🚪 Кабинеты", "⚙️ Настройки")
        tabButtons = labels.mapIndexed { idx, label ->
            Button(this).apply {
                text = label
                textSize = 11.5f
                isAllCaps = false
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    renderTab()
                }
            }
        }
        tabButtons.forEach { tabBar.addView(it) }
        root.addView(tabBar)

        setContentView(root)
        renderTab()
    }

    private fun renderTab() {
        tabButtons.forEachIndexed { idx, btn ->
            btn.setTextColor(if (idx == activeTab) cfg.accent.colorInt else Color.parseColor("#99FFFFFF"))
        }
        contentContainer.removeAllViews()
        when (activeTab) {
            0 -> renderHomeTab()
            1 -> renderScheduleTab()
            2 -> renderRoomsAndBellsTab()
            3 -> renderSettingsTab()
        }
    }

    // ==================== TAB 0: ГЛАВНАЯ ====================

    private fun renderHomeTab() {
        addTitle("GlassSchedule")

        // Живая карточка текущего состояния
        val state = ScheduleEngine.computeState(schedule, cfg)
        val previewCard = makeCard(borderColor = cfg.accent.colorInt).apply {
            if (state != null) {
                addView(makeLabel(state.header, 11f, cfg.accent.colorInt, bold = true))
                val room = if (state.lesson.room.isNotBlank()) " · каб. ${state.lesson.room}" else ""
                addView(makeLabel("${ScheduleEngine.emojiForSubject(state.lesson.subject)} ${state.lesson.subject.uppercase()}$room", 16f, Color.WHITE, bold = true, topMargin = 4))
                addView(makeLabel(state.timeDisplay, 24f, Color.WHITE, bold = true, topMargin = 4))
                addView(makeLabel("${state.fallbackSubtitle}  •  ${state.dateLabel}", 12.5f, Color.parseColor("#CCFFFFFF"), topMargin = 2))
                val next = state.upcoming.firstOrNull()
                if (next != null) {
                    val nr = if (next.room.isNotBlank()) " · каб. ${next.room}" else ""
                    addView(makeLabel("Потом: ${next.subject} (${next.start}$nr)", 12f, cfg.accent.colorInt, bold = true, topMargin = 8))
                }
            } else {
                addView(makeLabel("Нет уроков — сфоткай расписание или добавь вручную", 14f, Color.WHITE))
            }
        }
        contentContainer.addView(previewCard)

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
                renderTab()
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
                    renderTab()
                }
            }
        }

        // ИИ-сканер расписания по фото
        val scanCard = makeCard()
        scanCard.addView(makeLabel("📸 ИИ-сканер расписания (Gemini)", 14f, Color.WHITE, bold = true))
        if (isScanning) {
            scanCard.addView(makeLabel("Распознаю расписание по фото, подожди 3–5 сек...", 13f, cfg.accent.colorInt, topMargin = 8))
        } else {
            scanCard.addView(makeButton("📷 Сфоткать расписание") {
                pendingScanMode = "schedule"
                cameraLauncher.launch(null)
            })
            scanCard.addView(makeButton("🖼 Выбрать фото из галереи") {
                pendingScanMode = "schedule"
                galleryScanLauncher.launch("image/*")
            })
            scanCard.addView(makeButton("⏰ Сфоткать звонки отдельно") {
                pendingScanMode = "bells"
                cameraLauncher.launch(null)
            })
        }
        contentContainer.addView(scanCard)

        // Фильтр до 15:00
        val filterCard = makeCard()
        val sw = Switch(this).apply {
            text = "Только уроки до 15:00 (скрывать внеурочки)"
            setTextColor(Color.WHITE)
            isChecked = cfg.onlyBefore15
            setOnCheckedChangeListener { _, checked ->
                cfg.onlyBefore15 = checked
                Storage.saveConfig(this@MainActivity, cfg)
                renderTab()
            }
        }
        filterCard.addView(sw)
        contentContainer.addView(filterCard)
    }

    // ==================== TAB 1: ИТОГОВОЕ РАСПИСАНИЕ + РЕДАКТОР ====================

    private fun renderScheduleTab() {
        addTitle(if (cfg.onlyBefore15) "Расписание (до 15:00)" else "Итоговое расписание")

        // Переключатель дней Пн–Сб
        val dayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        for (d in 1..6) {
            val b = Button(this).apply {
                text = ScheduleEngine.shortDays[d]
                textSize = 11.5f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = roundedBg(if (d == selectedDay) cfg.accent.colorInt else Color.parseColor("#1D1D26"), 10f)
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                    marginEnd = if (d < 6) dp(4) else 0
                }
                setOnClickListener {
                    selectedDay = d
                    renderTab()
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
                val roomStr = if (lesson.room.isNotBlank()) " · каб. ${lesson.room}" else " · без каб."
                card.addView(makeLabel("${i + 1}. ${lesson.subject}", 15f, Color.WHITE, bold = true))
                card.addView(makeLabel("${lesson.start} – ${lesson.end}$roomStr", 12.5f, cfg.accent.colorInt, topMargin = 2))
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

        // 1. Быстрая расстановка кабинетов по предметам
        val roomCard = makeCard()
        roomCard.addView(makeLabel("🚪 Кабинеты по предметам (на всю неделю)", 14f, Color.WHITE, bold = true))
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
            roomCard.addView(makeButton("$subj  —  ${if (room.isBlank()) "указать каб." else "каб. $room"}") {
                showRoomBySubjectDialog(subj, room)
            })
        }
        contentContainer.addView(roomCard)

        // 2. Звонки вручную
        val bellsCard = makeCard()
        bellsCard.addView(makeLabel("⏰ Расписание звонков (нажми, чтобы изменить)", 14f, Color.WHITE, bold = true))
        schedule.bells.forEachIndexed { idx, bell ->
            bellsCard.addView(makeButton("${idx + 1}-й урок:   ${bell.start} – ${bell.end}") {
                showEditBellDialog(idx)
            })
        }
        bellsCard.addView(makeButton("+ Добавить звонок") {
            schedule.bells.add(BellSlot("16:00", "16:45"))
            Storage.saveSchedule(this, schedule)
            renderTab()
        })
        contentContainer.addView(bellsCard)
    }

    // ==================== TAB 3: НАСТРОЙКИ, ФОН, GLOW, API, ОБМЕН ====================

    private fun renderSettingsTab() {
        addTitle("Настройки")

        // Профиль
        val profCard = makeCard()
        val profTitle = if (cfg.userName.isBlank()) "👤 Профиль (не указан)" else "👤 ${cfg.userName} · ${cfg.userClass}"
        profCard.addView(makeLabel(profTitle, 14.5f, Color.WHITE, bold = true))
        profCard.addView(makeButton("Настроить имя и класс") { showProfileDialog() })
        contentContainer.addView(profCard)

        // Дизайн, размытое фото, цвет и уровень Glow
        val designCard = makeCard()
        designCard.addView(makeLabel("🎨 Дизайн, фото и Glow", 14.5f, Color.WHITE, bold = true))
        designCard.addView(makeLabel("Фон: ${cfg.style} · Цвет: ${cfg.accent.title} · Glow: ${cfg.glowLevel.title}", 12f, Color.parseColor("#B0FFFFFF"), topMargin = 3))
        designCard.addView(makeButton("🌌 Выбрать своё размытое фото на фон") { bgPhotoLauncher.launch("image/*") })
        designCard.addView(makeButton("🫧 Сменить стиль (Фото / Тёмный / Liquid Glass)") { showStylePicker() })
        designCard.addView(makeButton("🌈 Выбрать цвет подсветки (${cfg.accent.title})") { showColorPicker() })
        designCard.addView(makeButton("✨ Уровень Glow (${cfg.glowLevel.title})") { showGlowPicker() })
        contentContainer.addView(designCard)

        // Свой бесплатный API-ключ Gemini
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

        // Поделиться с другом (GLASS1:...)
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
                renderTab()
            }
            .setNegativeButton("Отмена", null)

        if (existing != null) {
            builder.setNeutralButton("Удалить") { _, _ ->
                list.removeAll { it.id == existing.id }
                Storage.saveSchedule(this, schedule)
                renderTab()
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
                renderTab()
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
                renderTab()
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
                renderTab()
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
                renderTab()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showStylePicker() {
        val items = arrayOf("🌌 Своё размытое фото", "🌑 Тёмное стекло", "🫧 Liquid Glass (прозрачный)")
        val keys = arrayOf("photo", "dark", "clear")
        AlertDialog.Builder(this)
            .setTitle("Стиль фона виджета")
            .setItems(items) { _, i ->
                cfg.style = keys[i]
                Storage.saveConfig(this, cfg)
                renderTab()
            }
            .show()
    }

    private fun showColorPicker() {
        val all = AccentPreset.entries
        AlertDialog.Builder(this)
            .setTitle("Цвет подсветки (Glow)")
            .setItems(all.map { it.title }.toTypedArray()) { _, i ->
                cfg.accent = all[i]
                Storage.saveConfig(this, cfg)
                renderTab()
            }
            .show()
    }

    private fun showGlowPicker() {
        val all = GlowLevel.entries
        AlertDialog.Builder(this)
            .setTitle("Уровень Glow")
            .setItems(all.map { it.title }.toTypedArray()) { _, i ->
                cfg.glowLevel = all[i]
                Storage.saveConfig(this, cfg)
                renderTab()
            }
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
                renderTab()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ==================== ХЕЛПЕРЫ ====================

    private fun runGeminiScan(bmp: Bitmap, mode: String) {
        isScanning = true
        renderTab()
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
                renderTab()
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

    private fun makeCard(borderColor: Int = Color.parseColor("#24FFFFFF")): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#14141C"), 16f, borderColor)
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { this.topMargin = dp(topMargin) }
        }
    }

    private fun makeButton(text: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBg(Color.parseColor("#1E1E28"), 11f)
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
            val fill = if (accent) Color.argb(65, Color.red(cfg.accent.colorInt), Color.green(cfg.accent.colorInt), Color.blue(cfg.accent.colorInt)) else Color.parseColor("#1E1E28")
            val stroke = if (accent) cfg.accent.colorInt else Color.parseColor("#2AFFFFFF")
            background = roundedBg(fill, 14f, stroke)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply { bottomMargin = dp(12) }
            setOnClickListener { onClick() }
        }
        contentContainer.addView(btn)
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
