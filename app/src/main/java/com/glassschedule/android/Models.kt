package com.glassschedule.android

import android.graphics.Color
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class Lesson(
    val id: String = UUID.randomUUID().toString(),
    var subject: String,
    var room: String,
    var start: String, // "HH:MM"
    var end: String    // "HH:MM"
)

data class BellSlot(
    var start: String,
    var end: String
)

data class ScheduleData(
    var bells: MutableList<BellSlot>,
    var days: MutableMap<Int, MutableList<Lesson>> // 1=Пн .. 6=Сб
) {
    fun toJson(): JSONObject {
        val root = JSONObject()
        val bellsArr = JSONArray()
        for (b in bells) {
            bellsArr.put(JSONObject().put("start", b.start).put("end", b.end))
        }
        root.put("bells", bellsArr)

        val daysObj = JSONObject()
        for ((day, list) in days) {
            val arr = JSONArray()
            for (l in list) {
                arr.put(
                    JSONObject()
                        .put("id", l.id)
                        .put("subject", l.subject)
                        .put("room", l.room)
                        .put("start", l.start)
                        .put("end", l.end)
                )
            }
            daysObj.put(day.toString(), arr)
        }
        root.put("days", daysObj)
        return root
    }

    companion object {
        fun defaultBells(): MutableList<BellSlot> = mutableListOf(
            BellSlot("08:30", "09:15"),
            BellSlot("09:25", "10:10"),
            BellSlot("10:25", "11:10"),
            BellSlot("11:25", "12:10"),
            BellSlot("12:20", "13:05"),
            BellSlot("13:15", "14:00"),
            BellSlot("14:10", "14:55"),
            BellSlot("15:05", "15:50"),
        )

        fun sample(): ScheduleData = ScheduleData(
            bells = defaultBells(),
            days = mutableMapOf(
                1 to mutableListOf(
                    Lesson(subject = "Разговоры о важном", room = "12", start = "08:30", end = "09:15"),
                    Lesson(subject = "Алгебра", room = "24", start = "09:25", end = "10:10"),
                    Lesson(subject = "Русский язык", room = "403", start = "10:25", end = "11:10"),
                    Lesson(subject = "Физика", room = "31", start = "11:25", end = "12:10"),
                    Lesson(subject = "Обществознание", room = "29", start = "12:20", end = "13:05"),
                ),
                2 to mutableListOf(
                    Lesson(subject = "Геометрия", room = "24", start = "08:30", end = "09:15"),
                    Lesson(subject = "Литература", room = "4", start = "09:25", end = "10:10"),
                    Lesson(subject = "Информатика", room = "30", start = "10:25", end = "11:10"),
                    Lesson(subject = "Химия", room = "33", start = "11:25", end = "12:10"),
                    Lesson(subject = "Физкультура", room = "зал", start = "12:20", end = "13:05"),
                ),
                3 to mutableListOf(
                    Lesson(subject = "Русский язык", room = "403", start = "08:30", end = "09:15"),
                    Lesson(subject = "Алгебра", room = "24", start = "09:25", end = "10:10"),
                    Lesson(subject = "Биология", room = "21", start = "10:25", end = "11:10"),
                    Lesson(subject = "География", room = "19", start = "11:25", end = "12:10"),
                ),
                4 to mutableListOf(
                    Lesson(subject = "Физика", room = "31", start = "08:30", end = "09:15"),
                    Lesson(subject = "История", room = "8", start = "09:25", end = "10:10"),
                    Lesson(subject = "Геометрия", room = "24", start = "10:25", end = "11:10"),
                    Lesson(subject = "Обществознание", room = "29", start = "11:25", end = "12:10"),
                ),
                5 to mutableListOf(
                    Lesson(subject = "География", room = "19", start = "08:30", end = "09:10"),
                    Lesson(subject = "Алгебра", room = "401", start = "09:30", end = "10:10"),
                    Lesson(subject = "Биология", room = "", start = "10:30", end = "11:10"),
                    Lesson(subject = "Физика", room = "", start = "11:30", end = "12:10"),
                ),
            )
        )

        fun fromJson(obj: JSONObject): ScheduleData {
            val bells = mutableListOf<BellSlot>()
            val bArr = obj.optJSONArray("bells")
            if (bArr != null) {
                for (i in 0 until bArr.length()) {
                    val b = bArr.optJSONObject(i) ?: continue
                    val s = b.optString("start")
                    val e = b.optString("end")
                    if (s.isNotEmpty() && e.isNotEmpty()) bells.add(BellSlot(s, e))
                }
            }
            if (bells.isEmpty()) bells.addAll(defaultBells())

            val days = mutableMapOf<Int, MutableList<Lesson>>()
            val dObj = obj.optJSONObject("days")
            if (dObj != null) {
                val keys = dObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val dayNum = k.toIntOrNull() ?: continue
                    val arr = dObj.optJSONArray(k) ?: continue
                    val list = mutableListOf<Lesson>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val subj = item.optString("subject").trim()
                        val start = item.optString("start").trim()
                        val end = item.optString("end").trim()
                        if (subj.isNotEmpty() && start.isNotEmpty() && end.isNotEmpty()) {
                            list.add(
                                Lesson(
                                    id = item.optString("id").ifEmpty { UUID.randomUUID().toString() },
                                    subject = subj,
                                    room = item.optString("room").trim(),
                                    start = start,
                                    end = end
                                )
                            )
                        }
                    }
                    days[dayNum] = list
                }
            }
            return ScheduleData(bells, days)
        }
    }
}

enum class AccentPreset(val key: String, val title: String, val colorInt: Int) {
    RED("red", "Красный", Color.parseColor("#FF4B4B")),
    CYAN("cyan", "Бирюзовый", Color.parseColor("#38E8FF")),
    BLUE("blue", "Синий", Color.parseColor("#4DA3FF")),
    PINK("pink", "Розовый", Color.parseColor("#FF4D8D")),
    PURPLE("purple", "Фиолетовый", Color.parseColor("#B36BFF")),
    GREEN("green", "Изумрудный", Color.parseColor("#34E89E")),
    ORANGE("orange", "Оранжевый", Color.parseColor("#FF9F43")),
    YELLOW("yellow", "Жёлтый", Color.parseColor("#FFD84D")),
    WHITE("white", "Белый", Color.WHITE);

    companion object {
        fun fromKey(k: String?): AccentPreset = entries.firstOrNull { it.key == k } ?: RED
    }
}

enum class GlowLevel(val key: String, val title: String, val radius: Float, val alpha: Int) {
    OFF("off", "Выкл", 0f, 0),
    SOFT("soft", "Слабый", 6f, 110),
    MEDIUM("medium", "Средний", 11f, 175),
    STRONG("strong", "Сильный", 16f, 235);

    companion object {
        fun fromKey(k: String?): GlowLevel = entries.firstOrNull { it.key == k } ?: MEDIUM
    }
}

enum class WidgetTemplate(val key: String, val title: String, val subtitle: String) {
    GLASS("glass", "Liquid Glass", "Крупное время, точки дня и карточка «Потом»"),
    RING("ring", "Ring Timer", "Кольцо-таймер до звонка и список уроков справа"),
    PHOTO("photo_aesthetic", "Photo Aesthetic", "Размытое фото, крупная дата и минимализм"),
    MINIMAL("minimal", "StandBy Focus", "Гигантское время, прогресс-бар и ничего лишнего"),
    SPLIT("split", "Весь день", "Все уроки дня в 2 колонки сразу на рабочем столе");

    companion object {
        fun fromKey(k: String?): WidgetTemplate = entries.firstOrNull { it.key == k } ?: GLASS
    }
}

data class AppConfig(
    var apiKey: String = "",
    var userName: String = "",
    var userClass: String = "",
    var template: WidgetTemplate = WidgetTemplate.GLASS,
    var style: String = "dark", // "photo" | "dark" | "clear"
    var accent: AccentPreset = AccentPreset.RED,
    var glowLevel: GlowLevel = GlowLevel.MEDIUM,
    var cornerRadiusDp: Int = 24,
    var bgDimAlpha: Int = 125, // 40..210
    var bgBlurLevel: Int = 14, // 0..24 (0=без размытия, 24=сильное)
    var minimalWidget: Boolean = false, // true = скрывает ‹ › ✨ на виджете
    var exactTimerFormat: Boolean = true, // true = 12:04 (Chronometer), false = "12 мин"
    var bellAlertMinutes: Int = 3, // 0 = выкл, 3 или 5 мин до звонка
    var onlyBefore15: Boolean = false,
    var widgetDayOffset: Int = 0,
    var widgetShowFull: Boolean = false,
    var aodEnabled: Boolean = false
) {
    fun toEditableCodeJson(): String {
        val obj = JSONObject()
        obj.put("template", template.key)
        obj.put("background", style)
        obj.put("accentColor", accent.key)
        obj.put("glowLevel", glowLevel.key)
        obj.put("cornerRadius", cornerRadiusDp)
        obj.put("dimStrength", bgDimAlpha)
        obj.put("blurLevel", bgBlurLevel)
        obj.put("minimalWidget", minimalWidget)
        obj.put("exactTimer", exactTimerFormat)
        obj.put("bellAlertMinutes", bellAlertMinutes)
        obj.put("onlyBefore15", onlyBefore15)
        return obj.toString(2)
    }

    fun applyEditableCodeJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw.trim())
            if (obj.has("template")) template = WidgetTemplate.fromKey(obj.optString("template"))
            if (obj.has("background")) {
                val b = obj.optString("background")
                if (b in listOf("photo", "dark", "clear")) style = b
            }
            if (obj.has("accentColor")) accent = AccentPreset.fromKey(obj.optString("accentColor"))
            if (obj.has("glowLevel")) glowLevel = GlowLevel.fromKey(obj.optString("glowLevel"))
            if (obj.has("cornerRadius")) cornerRadiusDp = obj.optInt("cornerRadius", 24).coerceIn(14, 30)
            if (obj.has("dimStrength")) bgDimAlpha = obj.optInt("dimStrength", 125).coerceIn(40, 210)
            if (obj.has("blurLevel")) bgBlurLevel = obj.optInt("blurLevel", 14).coerceIn(0, 24)
            if (obj.has("minimalWidget")) minimalWidget = obj.optBoolean("minimalWidget")
            if (obj.has("exactTimer")) exactTimerFormat = obj.optBoolean("exactTimer")
            if (obj.has("bellAlertMinutes")) bellAlertMinutes = obj.optInt("bellAlertMinutes", 3).coerceIn(0, 10)
            if (obj.has("onlyBefore15")) onlyBefore15 = obj.optBoolean("onlyBefore15")
            true
        } catch (_: Exception) {
            false
        }
    }
}

data class WidgetState(
    val header: String,
    val dateLabel: String,
    val lesson: Lesson,
    val timeDisplay: String,
    val countdownPrefix: String,
    val targetEpochMs: Long?,
    val fallbackSubtitle: String,
    val totalCount: Int,
    val activeIndex: Int,
    val upcoming: List<Lesson>,
    val isBreak: Boolean,
    val isSoon: Boolean
)

object ScheduleEngine {
    val dayNames = mapOf(
        1 to "ПОНЕДЕЛЬНИК", 2 to "ВТОРНИК", 3 to "СРЕДА",
        4 to "ЧЕТВЕРГ", 5 to "ПЯТНИЦА", 6 to "СУББОТА", 7 to "ВОСКРЕСЕНЬЕ"
    )
    val shortDays = mapOf(
        1 to "ПН", 2 to "ВТ", 3 to "СР", 4 to "ЧТ", 5 to "ПТ", 6 to "СБ", 7 to "ВС"
    )
    private val monthsGen = listOf(
        "янв", "фев", "мар", "апр", "мая", "июн",
        "июл", "авг", "сен", "окт", "ноя", "дек"
    )

    fun toMinutes(hhmm: String): Int? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun normalizeTime(raw: String): String? {
        val cleaned = raw.trim().replace(".", ":").replace("-", ":").replace(" ", ":")
        val mins = toMinutes(cleaned) ?: return null
        return "%02d:%02d".format(mins / 60, mins % 60)
    }

    fun weekdayNum(cal: Calendar): Int {
        val wd = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun, 2=Mon...
        return if (wd == Calendar.SUNDAY) 7 else wd - 1
    }

    fun formattedDate(cal: Calendar): String {
        val wd = weekdayNum(cal)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val month = cal.get(Calendar.MONTH).coerceIn(0, 11)
        return "${dayNames[wd] ?: ""}, $day ${monthsGen[month]}"
    }

    fun sortedLessons(schedule: ScheduleData, day: Int, onlyBefore15: Boolean): List<Lesson> {
        val list = schedule.days[day] ?: return emptyList()
        return list.filter { l ->
            val s = toMinutes(l.start)
            val e = toMinutes(l.end)
            l.subject.isNotBlank() && s != null && e != null && (!onlyBefore15 || s < 15 * 60)
        }.sortedBy { toMinutes(it.start) ?: 0 }
    }

    fun emojiForSubject(subject: String): String {
        val s = subject.lowercase()
        return when {
            s.contains("обществ") || s.contains("соц") -> "👥"
            s.contains("истор") || s.contains("право") -> "🏛️"
            s.contains("алгебр") || s.contains("геометр") || s.contains("матем") -> "📐"
            s.contains("русск") -> "📖"
            s.contains("литер") -> "📚"
            s.contains("англ") || s.contains("ин.яз") || s.contains("иностр") -> "🌍"
            s.contains("физик") -> "⚛️"
            s.contains("хим") -> "🔥"
            s.contains("биолог") -> "🌿"
            s.contains("географ") -> "🗺️"
            s.contains("информ") || s.contains("икт") -> "💻"
            s.contains("физк") || s.contains("спорт") -> "🏃"
            s.contains("музык") -> "🎵"
            s.contains("изо") -> "🎨"
            s.contains("обж") || s.contains("обзр") -> "🛡️"
            s.contains("разговор") -> "💬"
            else -> "📘"
        }
    }

    private fun todayEpoch(hhmm: String, now: Calendar): Long? {
        val mins = toMinutes(hhmm) ?: return null
        val target = now.clone() as Calendar
        target.set(Calendar.HOUR_OF_DAY, mins / 60)
        target.set(Calendar.MINUTE, mins % 60)
        target.set(Calendar.SECOND, 0)
        target.set(Calendar.MILLISECOND, 0)
        return target.timeInMillis
    }

    fun computeState(schedule: ScheduleData, config: AppConfig, now: Calendar = Calendar.getInstance()): WidgetState? {
        if (config.widgetDayOffset != 0) {
            val target = now.clone() as Calendar
            target.add(Calendar.DAY_OF_YEAR, config.widgetDayOffset)
            val dayNum = weekdayNum(target)
            val lessons = sortedLessons(schedule, dayNum, config.onlyBefore15)
            val label = formattedDate(target)
            val first = lessons.firstOrNull()
            return if (first != null) {
                WidgetState(
                    header = dayNames[dayNum] ?: "ДЕНЬ",
                    dateLabel = label,
                    lesson = first,
                    timeDisplay = "${first.start} – ${first.end}",
                    countdownPrefix = "",
                    targetEpochMs = null,
                    fallbackSubtitle = "Всего уроков: ${lessons.size}",
                    totalCount = lessons.size,
                    activeIndex = 0,
                    upcoming = lessons.drop(1),
                    isBreak = false,
                    isSoon = false
                )
            } else {
                WidgetState(
                    header = dayNames[dayNum] ?: "ВЫХОДНОЙ",
                    dateLabel = label,
                    lesson = Lesson(subject = "Выходной", room = "", start = "--:--", end = "--:--"),
                    timeDisplay = "Нет уроков",
                    countdownPrefix = "",
                    targetEpochMs = null,
                    fallbackSubtitle = "Можно отдыхать",
                    totalCount = 0,
                    activeIndex = 0,
                    upcoming = emptyList(),
                    isBreak = false,
                    isSoon = false
                )
            }
        }

        val todayNum = weekdayNum(now)
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val todayLessons = sortedLessons(schedule, todayNum, config.onlyBefore15)
        val todayLabel = formattedDate(now)

        for (i in todayLessons.indices) {
            val l = todayLessons[i]
            val start = toMinutes(l.start) ?: continue
            val end = toMinutes(l.end) ?: continue

            if (nowMin in start until end) {
                return WidgetState(
                    header = "СЕЙЧАС ИДЁТ",
                    dateLabel = todayLabel,
                    lesson = l,
                    timeDisplay = "${l.start} – ${l.end}",
                    countdownPrefix = "осталось ",
                    targetEpochMs = todayEpoch(l.end, now),
                    fallbackSubtitle = "осталось ${end - nowMin} мин",
                    totalCount = todayLessons.size,
                    activeIndex = i,
                    upcoming = todayLessons.drop(i + 1),
                    isBreak = false,
                    isSoon = false
                )
            }

            if (nowMin < start) {
                val minsLeft = start - nowMin
                val soonThreshold = if (config.bellAlertMinutes > 0) config.bellAlertMinutes else 3
                val isSoon = minsLeft <= soonThreshold
                if (i > 0) {
                    val prev = todayLessons[i - 1]
                    val prevEnd = toMinutes(prev.end) ?: start
                    val breakLen = (start - prevEnd).coerceAtLeast(1)
                    return WidgetState(
                        header = if (isSoon) "🔔 СКОРО УРОК" else "ПЕРЕМЕНА · $breakLen МИН",
                        dateLabel = todayLabel,
                        lesson = l,
                        timeDisplay = "${prev.end} – ${l.start}",
                        countdownPrefix = if (isSoon) "скоро урок · " else "конец через ",
                        targetEpochMs = todayEpoch(l.start, now),
                        fallbackSubtitle = if (isSoon) "скоро урок ($minsLeft мин)" else "конец через $minsLeft мин",
                        totalCount = todayLessons.size,
                        activeIndex = i,
                        upcoming = todayLessons.drop(i + 1),
                        isBreak = true,
                        isSoon = isSoon
                    )
                }
                return WidgetState(
                    header = if (isSoon) "🔔 СКОРО УРОК" else "СЛЕДУЮЩИЙ УРОК",
                    dateLabel = todayLabel,
                    lesson = l,
                    timeDisplay = "${l.start} – ${l.end}",
                    countdownPrefix = if (isSoon) "скоро урок · " else "через ",
                    targetEpochMs = todayEpoch(l.start, now),
                    fallbackSubtitle = if (isSoon) "скоро урок ($minsLeft мин)" else "через $minsLeft мин",
                    totalCount = todayLessons.size,
                    activeIndex = i,
                    upcoming = todayLessons.drop(i + 1),
                    isBreak = false,
                    isSoon = isSoon
                )
            }
        }

        for (offset in 1..7) {
            val nextCal = now.clone() as Calendar
            nextCal.add(Calendar.DAY_OF_YEAR, offset)
            val nextDay = weekdayNum(nextCal)
            val lessons = sortedLessons(schedule, nextDay, config.onlyBefore15)
            val first = lessons.firstOrNull()
            if (first != null) {
                return WidgetState(
                    header = if (offset == 1) "ЗАВТРА" else (dayNames[nextDay] ?: "ДАЛЕЕ"),
                    dateLabel = formattedDate(nextCal),
                    lesson = first,
                    timeDisplay = "${first.start} – ${first.end}",
                    countdownPrefix = "",
                    targetEpochMs = null,
                    fallbackSubtitle = "1-й урок",
                    totalCount = lessons.size,
                    activeIndex = 0,
                    upcoming = lessons.drop(1),
                    isBreak = false,
                    isSoon = false
                )
            }
        }
        return null
    }

    // Код обмена GLASS1:... (Дизайн + Шаблон + Расписание без личного API-ключа)
    fun encodeShareCode(author: String, schedule: ScheduleData?, config: AppConfig, includeDesign: Boolean): String {
        val obj = JSONObject()
        obj.put("author", author.ifBlank { "Друг" })
        if (schedule != null) obj.put("schedule", schedule.toJson())
        if (includeDesign) {
            obj.put("template", config.template.key)
            obj.put("style", config.style)
            obj.put("accent", config.accent.key)
            obj.put("glow", config.glowLevel.key)
            obj.put("cornerRadius", config.cornerRadiusDp)
            obj.put("dimStrength", config.bgDimAlpha)
            obj.put("onlyBefore15", config.onlyBefore15)
        }
        val bytes = obj.toString().toByteArray(Charsets.UTF_8)
        return "GLASS1:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun decodeShareCode(raw: String): JSONObject? {
        return try {
            val clean = raw.trim().removePrefix("GLASS1:")
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}
