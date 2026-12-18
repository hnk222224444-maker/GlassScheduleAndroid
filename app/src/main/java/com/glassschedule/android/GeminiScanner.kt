package com.glassschedule.android

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object GeminiScanner {
    private val models = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.5-flash",
        "gemini-3.0-flash",
        "gemini-2.5-flash-lite",
    )

    suspend fun testKey(apiKey: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return@withContext false to "Введи ключ"
        try {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models?key=$encoded").openConnection() as HttpURLConnection)
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            val code = conn.responseCode
            conn.disconnect()
            if (code == 200) true to "Подключено ✅" else false to "Ключ неверный ❌ ($code)"
        } catch (e: Exception) {
            false to "Нет сети / нужен VPN"
        }
    }

    suspend fun scanPhoto(
        bitmap: Bitmap,
        apiKey: String,
        mode: String,
        current: ScheduleData
    ): ScheduleData = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Сначала введи свой бесплатный API-ключ Gemini в Настройках." }

        val scaled = downscale(bitmap, 1400)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val prompt = if (mode == "bells") {
            """
            На фото расписание звонков школы. Извлеки время начала и конца каждого урока (1, 2, 3, ...) в формате HH:MM и примени его к существующему расписанию:
            ${current.toJson()}
            Верни ТОЛЬКО обновлённый JSON в формате {"days":{"1":[{"subject":"...","room":"...","start":"HH:MM","end":"HH:MM"}]}}.
            """.trimIndent()
        } else {
            """
            Ты — точный парсер школьного расписания. На фото — расписание уроков.
            Извлеки все учебные дни и уроки в строгий JSON формата:
            {"days":{"1":[{"subject":"Название предмета","room":"номер кабинета или пустая строка","start":"08:30","end":"09:15"}]}}
            Правила:
            - Ключи дней: "1"=Понедельник, "2"=Вторник, "3"=Среда, "4"=Четверг, "5"=Пятница, "6"=Суббота.
            - Если на фото указано время звонков — используй его.
            - Если время звонков НЕ указано — подставь стандартные:
              1: 08:30-09:15, 2: 09:25-10:10, 3: 10:25-11:10, 4: 11:25-12:10, 5: 12:20-13:05, 6: 13:15-14:00, 7: 14:10-14:55, 8: 15:05-15:50.
            - В поле "room" пиши только номер кабинета без слова "каб.".
            - Верни ТОЛЬКО валидный JSON.
            """.trimIndent()
        }

        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text", prompt))
                    .put(JSONObject().put("inlineData", JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", b64)
                    ))
                )
            ))
            put("generationConfig", JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.1)
            )
        }.toString()

        var lastError = "Неизвестная ошибка Gemini API"
        val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")

        for (model in models) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$encodedKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 25000
                    readTimeout = 45000
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                conn.disconnect()

                val resp = JSONObject(text)
                if (resp.has("error")) {
                    val err = resp.getJSONObject("error")
                    val msg = err.optString("message", "Ошибка Gemini API")
                    val code = err.optInt("code", 0)
                    lastError = msg
                    if (code == 503 || code == 429 || code == 404 ||
                        msg.contains("high demand", true) ||
                        msg.contains("no longer available", true) ||
                        msg.contains("overloaded", true)
                    ) {
                        continue
                    }
                    throw IllegalStateException(msg)
                }

                val rawJson = resp.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.replace("```json", "")
                    ?.replace("```", "")
                    ?.trim()

                if (!rawJson.isNullOrEmpty()) {
                    val parsed = ScheduleData.fromJson(JSONObject(rawJson))
                    parsed.bells = current.bells
                    return@withContext parsed
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                lastError = e.message ?: "Ошибка сети"
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun downscale(bmp: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bmp.width, bmp.height)
        if (maxSide <= maxDim) return bmp
        val scale = maxDim.toFloat() / maxSide
        return Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
    }
}
