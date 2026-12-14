package com.boran.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

data class UiElement(
    val index: Int,
    val label: String,
    val isClickable: Boolean,
    val node: AccessibilityNodeInfo
)

class BoranAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: BoranAccessibilityService? = null
    }

    private var lastElements: List<UiElement> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Olaylar anlık olarak rootInActiveWindow üzerinden okunur.
    }

    override fun onInterrupt() {
        // Servis kesintiye uğradığında
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance == this) {
            instance = null
        }
    }

    fun readScreenElements(): Pair<String, List<UiElement>> {
        val root = rootInActiveWindow ?: return Pair("Ekran içeriği okunamadı (rootInActiveWindow null).", emptyList())
        val collected = mutableListOf<UiElement>()
        val sb = StringBuilder()
        val activePkg = root.packageName?.toString() ?: "bilinmeyen"
        sb.appendLine("Aktif Paket: $activePkg")

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val label = when {
                text.isNotEmpty() && desc.isNotEmpty() && text != desc -> "$text ($desc)"
                text.isNotEmpty() -> text
                desc.isNotEmpty() -> desc
                else -> ""
            }

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val hasArea = rect.width() > 0 && rect.height() > 0

            if (hasArea && (label.isNotEmpty() || node.isClickable)) {
                val idx = collected.size
                val displayLabel = if (label.isNotEmpty()) label else "[Tıklanabilir Öğe ${node.className?.toString()?.substringAfterLast('.') ?: "View"}]"
                collected.add(UiElement(idx, displayLabel, node.isClickable, node))
                sb.appendLine("[$idx] ${if (node.isClickable) "BUTON/TIKLANABİLİR" else "METİN"}: $displayLabel")
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        traverse(root)
        lastElements = collected

        if (collected.isEmpty()) {
            sb.appendLine("Ekranda okunabilir metin veya buton bulunamadı.")
        }
        return Pair(sb.toString(), collected)
    }

    fun clickByIndex(index: Int): Boolean {
        val target = lastElements.getOrNull(index) ?: return false
        var current: AccessibilityNodeInfo? = target.node
        while (current != null) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        return target.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun clickByText(queryText: String): Boolean {
        val lower = queryText.trim().lowercase()
        val match = lastElements.firstOrNull {
            it.label.lowercase().contains(lower)
        } ?: return false

        var current: AccessibilityNodeInfo? = match.node
        while (current != null) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        return match.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun scrollForward(): Boolean {
        val root = rootInActiveWindow ?: return false
        fun findScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isScrollable) return node
            for (i in 0 until node.childCount) {
                val found = findScrollable(node.getChild(i))
                if (found != null) return found
            }
            return null
        }
        val scrollable = findScrollable(root) ?: root
        return scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }

    fun pressBack(): Boolean {
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun openPackage(packageName: String): Boolean {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launchIntent)
        return true
    }
}
