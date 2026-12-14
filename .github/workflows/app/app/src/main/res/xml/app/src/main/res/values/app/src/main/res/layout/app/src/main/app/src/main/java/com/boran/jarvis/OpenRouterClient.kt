package com.boran.jarvis

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class OpenRouterClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun decideNextAction(
        apiKey: String,
        model: String,
        goal: String,
        screenSummary: String,
        history: List<String>
    ): String {
        val systemPrompt = """
            Sen Android telefon ekranını okuyup butonlara basarak görev yapan otonom bir asistansın (BoranJarvis).
            Sana kullanıcının hedefi, geçmiş adımlar ve şu an ekrandaki tıklanabilir/metinli öğelerin listesi verilecek.
            Yalnızca geçerli tek bir JSON nesnesi döndür. Başka açıklama yazma.

            Desteklenen aksiyonlar:
            1. {"action":"open_app","package_name":"com.android.chrome","reason":"..."}
               Not: ZArchiver paket adı genelde "ru.zdevs.zarchiver" şeklindedir.
            2. {"action":"click_index","index":3,"reason":"..."}
               Not: Listedeki [3] numaralı öğeye basar.
            3. {"action":"click_text","text":"Sil","reason":"..."}
            4. {"action":"scroll_down","reason":"..."}
            5. {"action":"back","reason":"..."}
            6. {"action":"done","reason":"Görev tamamlandı."}

            Kritik kural: Dosya veya fotoğraf silme gibi geri döndürülemez bir onay/sil butonuna basmadan önce ekrandaki öğeleri dikkatle incele ve hedefin gerçekten o öğelerle eşleştiğinden emin ol.
        """.trimIndent()

        val userContent = buildString {
            appendLine("HEDEF: $goal")
            appendLine("GEÇMİŞ ADIMLAR:")
            if (history.isEmpty()) {
                appendLine("- Henüz adım atılmadı")
            } else {
                history.takeLast(8).forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("ŞU ANKİ EKRAN ÖĞELERİ:")
            appendLine(screenSummary)
        }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userContent))
        }

        val bodyJson = JSONObject().apply {
            put("model", model.ifBlank { "openrouter/free" })
            put("messages", messages)
            put("temperature", 0.1)
        }

        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("HTTP-Referer", "https://github.com/boranjarvisim")
            .addHeader("X-Title", "BoranJarvis")
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw Exception("OpenRouter HTTP ${response.code}: $raw")
            }
            val json = JSONObject(raw)
            val choices = json.optJSONArray("choices")
            val content = choices?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            return extractJsonObject(content)
        }
    }

    private fun extractJsonObject(text: String): String {
        val cleaned = text
            .replace("```json", "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start != -1 && end != -1 && end > start) {
            return cleaned.substring(start, end + 1)
        }
        return """{"action":"done","reason":"Modelden geçerli JSON alınamadı: $cleaned"}"""
    }
}
