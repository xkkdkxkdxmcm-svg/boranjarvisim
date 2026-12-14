package com.boran.jarvis

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.boran.jarvis.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val openRouterClient = OpenRouterClient()
    private var agentJob: Job? = null

    private val prefs by lazy {
        getSharedPreferences("boran_jarvis_prefs", Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.etApiKey.setText(prefs.getString("api_key", "") ?: "")
        binding.etModel.setText(prefs.getString("model", "openrouter/free") ?: "openrouter/free")

        binding.btnSaveConfig.setOnClickListener {
            val apiKey = binding.etApiKey.text.toString().trim()
            val model = binding.etModel.text.toString().trim().ifBlank { "openrouter/free" }
            prefs.edit()
                .putString("api_key", apiKey)
                .putString("model", model)
                .apply()
            Toast.makeText(this, "API ve model kaydedildi.", Toast.LENGTH_SHORT).show()
        }

        binding.btnOpenAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnStartTask.setOnClickListener {
            startAutonomousLoop()
        }

        binding.btnStopTask.setOnClickListener {
            stopAutonomousLoop("Kullanıcı tarafından durduruldu.")
        }
    }

    private fun startAutonomousLoop() {
        val apiKey = binding.etApiKey.text.toString().trim()
        val model = binding.etModel.text.toString().trim().ifBlank { "openrouter/free" }
        val goal = binding.etCommand.text.toString().trim()

        if (apiKey.isEmpty()) {
            Toast.makeText(this, "Önce OpenRouter API anahtarını girin.", Toast.LENGTH_SHORT).show()
            return
        }
        if (goal.isEmpty()) {
            Toast.makeText(this, "Lütfen yapılacak görevi yazın.", Toast.LENGTH_SHORT).show()
            return
        }
        if (BoranAccessibilityService.instance == null) {
            Toast.makeText(this, "Önce Erişilebilirlik iznini aktif edin.", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }

        prefs.edit().putString("api_key", apiKey).putString("model", model).apply()

        agentJob?.cancel()
        binding.tvLog.text = ""
        appendLog("Görev başlatıldı: $goal")
        binding.tvStatus.text = "Durum: Çalışıyor..."

        agentJob = CoroutineScope(Dispatchers.Main).launch {
            val history = mutableListOf<String>()
            val maxSteps = 25

            for (step in 1..maxSteps) {
                if (!isActive) break

                val service = BoranAccessibilityService.instance
                if (service == null) {
                    stopAutonomousLoop("Erişilebilirlik servisi bağlantısı koptu.")
                    return@launch
                }

                val (screenSummary, _) = withContext(Dispatchers.Main) {
                    service.readScreenElements()
                }

                appendLog("Adım $step: Ekran okundu, modelden karar isteniyor...")

                val decisionJson = try {
                    withContext(Dispatchers.IO) {
                        openRouterClient.decideNextAction(
                            apiKey = apiKey,
                            model = model,
                            goal = goal,
                            screenSummary = screenSummary,
                            history = history
                        )
                    }
                } catch (e: Exception) {
                    stopAutonomousLoop("Hata: ${e.message}")
                    return@launch
                }

                val decision = try {
                    JSONObject(decisionJson)
                } catch (e: Exception) {
                    stopAutonomousLoop("JSON ayrıştırma hatası: $decisionJson")
                    return@launch
                }

                val action = decision.optString("action", "done")
                val reason = decision.optString("reason", "")
                appendLog("Karar ($action): $reason")

                val executed = withContext(Dispatchers.Main) {
                    when (action) {
                        "open_app" -> {
                            val pkg = decision.optString("package_name", "")
                            service.openPackage(pkg)
                        }
                        "click_index" -> {
                            val idx = decision.optInt("index", -1)
                            service.clickByIndex(idx)
                        }
                        "click_text" -> {
                            val txt = decision.optString("text", "")
                            service.clickByText(txt)
                        }
                        "scroll_down" -> {
                            service.scrollForward()
                        }
                        "back" -> {
                            service.pressBack()
                        }
                        "done" -> {
                            true
                        }
                        else -> false
                    }
                }

                history.add("Adım $step -> $action ($reason) | Başarılı: $executed")

                if (action == "done") {
                    stopAutonomousLoop("Tamamlandı: $reason")
                    return@launch
                }

                delay(1600)
            }

            stopAutonomousLoop("Maksimum adım sınırına ulaşıldı.")
        }
    }

    private fun stopAutonomousLoop(statusMessage: String) {
        agentJob?.cancel()
        agentJob = null
        binding.tvStatus.text = "Durum: $statusMessage"
        appendLog(statusMessage)
    }

    private fun appendLog(line: String) {
        val prev = binding.tvLog.text.toString()
        val updated = if (prev == "Adım kayıtları burada görünecek..." || prev.isBlank()) {
            "• $line"
        } else {
            "$prev\n• $line"
        }
        binding.tvLog.text = updated
    }

    override fun onDestroy() {
        super.onDestroy()
        agentJob?.cancel()
    }
}
