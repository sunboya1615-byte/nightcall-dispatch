package com.nightcall.dispatch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 크롬/삼성인터넷 화면을 읽어 '출동하기'를 대신 누르는 접근성 서비스.
 * 이 앱이 출동을 시작한 동안만 동작 (BrowserDispatch.active). 브라우저 외 앱은 읽지 않음(xml packageNames).
 */
class BrowserA11yService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        Prefs(this).log("접근성 서비스 연결됨 (브라우저 버튼 누르기)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (BrowserDispatch.active) BrowserDispatch.poke()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** 브라우저 창들의 루트 노드 */
    fun browserRoots(pkg: String): List<UiNode> {
        val list = ArrayList<UiNode>()
        try {
            for (w in windows) {
                val r = w.root ?: continue
                if (r.packageName?.toString() == pkg) list += A11yNode(r, null)
            }
        } catch (_: Exception) {}
        if (list.isEmpty()) rootInActiveWindow?.let { if (it.packageName?.toString() == pkg) list += A11yNode(it, null) }
        return list
    }

    /** r 의 가운데를 브라우저보다 위에 있는 다른 창(전화 수신 화면, 알림 팝업 등)이 덮고 있으면 그 창 이름 */
    fun coveredBy(pkg: String, r: Rect): String? {
        try {
            val ws = windows
            val browserLayer = ws.filter { it.root?.packageName?.toString() == pkg }.maxOfOrNull { it.layer } ?: return null
            val b = Rect()
            for (w in ws) {
                if (w.layer <= browserLayer || w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                w.getBoundsInScreen(b)
                if (b.contains(r.centerX(), r.centerY()))
                    return w.title?.toString()?.takeIf { it.isNotBlank() } ?: w.root?.packageName?.toString() ?: "다른 앱"
            }
        } catch (_: Exception) {}
        return null
    }

    fun tap(r: Rect, done: (Boolean) -> Unit) {
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 70)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = done(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = done(false)
        }, null)
        if (!ok) done(false)
    }

    companion object {
        @Volatile var instance: BrowserA11yService? = null

        fun isEnabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, BrowserA11yService::class.java).flattenToString()
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(me, ignoreCase = true) || it.equals(ComponentName(ctx, BrowserA11yService::class.java).flattenToShortString(), true) }
        }
    }
}

/** AccessibilityNodeInfo → UiNode */
class A11yNode(val info: AccessibilityNodeInfo, private val p: UiNode?) : UiNode {
    override val text get() = info.text?.toString()
    override val desc get() = info.contentDescription?.toString()
    override val className get() = info.className?.toString()
    override val viewId get() = info.viewIdResourceName
    override val isClickable get() = info.isClickable
    override val isEnabled get() = info.isEnabled
    override val isVisible get() = info.isVisibleToUser
    override val bounds: Rect get() = Rect().also { info.getBoundsInScreen(it) }
    override val parent: UiNode? get() = p ?: info.parent?.let { A11yNode(it, null) }
    override val children: List<UiNode>
        get() = (0 until info.childCount).mapNotNull { i -> info.getChild(i)?.let { A11yNode(it, this) } }
}
