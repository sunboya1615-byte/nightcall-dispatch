package com.nightcall.dispatch

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * 출동 링크를 열고 "출동하기" 버튼을 찾아 누르는 화면.
 *
 * 누르는 순서
 *  1) 실제 손가락 터치와 똑같은 터치 이벤트(MotionEvent)를 버튼 위치에 보냄
 *  2) 반응이 없으면 자바스크립트로 클릭 이벤트 발생
 *  3) 그래도 남아있으면 터치 한번 더
 *  확인창(confirm)/확인 팝업이 뜨면 자동으로 "확인"
 */
class DispatchActivity : Activity() {

    private enum class Phase { LOADING, SEARCHING, VERIFYING, DONE }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var clickerJs: String

    private var url = ""
    private var test = false
    private var phase = Phase.LOADING
    private var startedAt = 0L
    private var lastLoadAt = 0L
    private var reloads = 0
    private var attempts = 0
    private var lastAttemptAt = 0L
    private var verifyStartedAt = 0L
    private var goneCount = 0
    private var confirmClicks = 0
    private var dialogsAccepted = 0
    private var runId = 0
    private var clickAt = 0L       // 버튼을 누를 시각 (elapsedRealtime), 0=아직 버튼 못봄
    private var resumed = false
    private var cpuLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        clickerJs = assets.open("clicker.js").bufferedReader().use { it.readText() }
        wakeScreen()
        buildUi()
        log("출동 화면 열림 (${DispatchLauncher.deviceState(this)})")
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        web.onResume(); web.resumeTimers()
    }

    override fun onPause() {
        resumed = false
        super.onPause() // WebView 는 일부러 멈추지 않음 (화면 꺼져도 계속 진행)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val newUrl = intent.getStringExtra(EXTRA_URL) ?: return
        if (newUrl == url && phase != Phase.DONE) return // 같은 링크 처리 중 (알림으로 또 열린 경우)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent) {
        getSystemService(NotificationManager::class.java).cancel(Notifier.ID_DISPATCH)
        url = i.getStringExtra(EXTRA_URL) ?: run { finish(); return }
        test = i.getBooleanExtra(EXTRA_TEST, false)
        start()
    }

    private fun wakeScreen() {
        val pm = getSystemService(PowerManager::class.java)
        try {
            // 출동 처리 끝날 때까지 CPU 유지 (화면 꺼져도 타이머가 멈추지 않게)
            cpuLock?.let { if (it.isHeld) it.release() }
            cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nightcall:run").apply {
                setReferenceCounted(false); acquire(10 * 60 * 1000L)
            }
            if (!pm.isInteractive) {
                @Suppress("DEPRECATION")
                pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "nightcall:screen")
                    .acquire(20_000)
            }
        } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
    }

    private lateinit var stepView: TextView
    private lateinit var alarmBtn: TextView

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildUi() {
        val u = Ui(this)
        window.statusBarColor = C.BG
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }

        // 상단 상태 카드
        val head = u.col(16, 14).apply { background = u.round(C.CARD, 18, C.STROKE) }
        stepView = u.text("출동 페이지", 12f, C.MUTED, bold = true).apply { letterSpacing = 0.08f }
        head.addView(stepView)
        status = u.text("", 15f, C.LIME, bold = true)
        head.addView(status, u.lp(top = 4))
        root.addView(head, u.lp(top = 10, start = 10, end = 10))

        // 알람 끄기 (울릴 때만 보임)
        alarmBtn = u.text("🔔  알람 끄기", 20f, android.graphics.Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER; setPadding(0, u.dp(18), 0, u.dp(18))
            background = u.ripple(C.LIME, 16); isClickable = true
            visibility = android.view.View.GONE
            setOnClickListener { AlarmPlayer.stop(this@DispatchActivity) }
        }
        root.addView(alarmBtn, u.lp(top = 8, start = 10, end = 10))

        web = WebView(this)
        val webBox = android.widget.FrameLayout(this).apply {
            background = u.round(C.CARD, 14, C.STROKE); setPadding(u.dp(1), u.dp(1), u.dp(1), u.dp(1)); clipToOutline = true
            addView(web, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        root.addView(webBox, u.lp(MATCH_PARENT, 0, 1f, top = 8, start = 10, end = 10))

        val bar = u.row().apply { setPadding(u.dp(10), u.dp(10), u.dp(10), u.dp(12)) }
        bar.addView(u.secondary("↻ 다시 시도") { start() }, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        bar.addView(u.secondary("새로고침") { web.reload() }, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        bar.addView(u.secondary("닫기", C.SUB) { AlarmPlayer.stop(this); finish() }, u.lp(0, WRAP_CONTENT, 1f))
        root.addView(bar)
        setContentView(root)

        AlarmPlayer.listener = { ringing -> runOnUiThread { alarmBtn.visibility = if (ringing) android.view.View.VISIBLE else android.view.View.GONE } }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url.toString()
                // tel:, intent: 등은 외부로, http(s)는 이 화면에서 계속
                if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("file:///android_asset/")) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (_: Exception) {}
                return true
            }

            override fun onPageFinished(view: WebView, u: String) {
                inject()
                if (phase == Phase.LOADING) {
                    phase = Phase.SEARCHING
                    setStatus("페이지 열림 — '${prefs.buttonTexts}' 버튼 찾는 중…")
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            // 페이지의 confirm("출동하시겠습니까?") 같은 확인창 자동 승인
            override fun onJsConfirm(view: WebView, u: String, message: String, result: JsResult): Boolean {
                dialogsAccepted++
                log("확인창 자동 승인: \"$message\"")
                result.confirm(); return true
            }

            override fun onJsAlert(view: WebView, u: String, message: String, result: JsResult): Boolean {
                log("알림창: \"$message\"")
                setStatus("알림창: $message")
                result.confirm(); return true
            }
        }
    }

    private fun start() {
        runId++
        phase = Phase.LOADING
        startedAt = SystemClock.elapsedRealtime()
        lastLoadAt = startedAt
        reloads = 0; attempts = 0; goneCount = 0; confirmClicks = 0; dialogsAccepted = 0
        lastAttemptAt = 0; verifyStartedAt = 0; clickAt = 0
        try { cpuLock?.acquire(10 * 60 * 1000L) } catch (_: Exception) {}
        web.onResume(); web.resumeTimers()
        stepView.text = if (test) "테스트 · 앱 내장 페이지" else "출동 · " + url.removePrefix("https://")
        status.setTextColor(C.LIME)
        setStatus("출동 페이지 여는 중…")
        web.loadUrl(url)
        val id = runId
        ui.postDelayed({ if (id == runId) tick(id) }, 500)
    }

    private fun cfgJson(): String = JSONObject().apply {
        put("targets", JSONArray(prefs.list(prefs.buttonTexts)))
        put("confirm", JSONArray(prefs.list(prefs.confirmTexts)))
        put("exclude", JSONArray(listOf("취소")))
    }.toString()

    private fun inject() = web.evaluateJavascript(clickerJs, null)

    private fun js(expr: String, cb: (JSONObject?) -> Unit) {
        web.evaluateJavascript("(function(){try{$clickerJs;return $expr;}catch(e){return {error:String(e)};}})()") { v ->
            val obj = try { if (v != null && v.startsWith("{")) JSONObject(v) else null } catch (e: Exception) { null }
            cb(obj)
        }
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - startedAt

    // ----- 메인 루프 -----
    private fun tick(id: Int) {
        if (id != runId || isFinishing || phase == Phase.DONE) return
        val timeout = prefs.timeoutSec * 1000L + (prefs.clickDelayMax * 1000).toLong()
        if (elapsed() > timeout) {
            js("__NC.state()") { st ->
                val closed = st?.optBoolean("closed") == true
                finish(false, if (closed) "이미 마감된 출동입니다 (버튼 없음)" else "시간 초과: 버튼을 찾지 못했습니다", st?.optString("snippet"))
            }
            return
        }
        if (phase == Phase.LOADING && SystemClock.elapsedRealtime() - lastLoadAt < 15_000) {
            ui.postDelayed({ tick(id) }, 300); return
        }
        if (phase == Phase.LOADING) phase = Phase.SEARCHING // onPageFinished 가 안 와도 진행

        if (phase == Phase.VERIFYING) { verify(id); return }

        js("__NC.find('main', ${cfgJson()})") { r ->
            if (id != runId || phase == Phase.DONE) return@js
            when {
                r == null -> ui.postDelayed({ tick(id) }, 400)
                r.optBoolean("found") && !r.optBoolean("disabled") -> {
                    if (!prefs.autoClick && !test) {
                        finish(true, "출동 버튼을 찾았습니다 (자동 클릭 꺼짐 — 직접 눌러주세요)", null, keepOpen = true)
                        return@js
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (clickAt == 0L) {
                        val d = ClickTiming.pickDelayMs(prefs.clickDelayMin, prefs.clickDelayMax)
                        clickAt = now + d
                        log("버튼 발견 <${r.optString("tag")}> '${r.optString("text")}' (${elapsed()}ms)" +
                            if (d > 0) " → %.1f초 후 누름".format(d / 1000.0) else "")
                    }
                    val remain = clickAt - now
                    if (remain > 0) {
                        setStatus("버튼 발견 — %.1f초 후 누릅니다".format(remain / 1000.0))
                        ui.postDelayed({ tick(id) }, minOf(remain, 200L)); return@js
                    }
                    setStatus("'${r.optString("text")}' 누름!")
                    clickAttempt(r)
                    phase = Phase.VERIFYING
                    verifyStartedAt = SystemClock.elapsedRealtime()
                    ui.postDelayed({ tick(id) }, 700)
                }
                r.optBoolean("found") -> {
                    setStatus("버튼은 있지만 아직 비활성 상태 — 대기 중…")
                    ui.postDelayed({ tick(id) }, 250)
                }
                else -> {
                    val sinceLoad = SystemClock.elapsedRealtime() - lastLoadAt
                    if (r.optBoolean("closed") && sinceLoad > 4000) {
                        finish(false, "이미 마감된 출동입니다", r.optString("snippet")); return@js
                    }
                    // 버튼이 한참 안 나오면 새로고침 (최대 2회)
                    if (sinceLoad > prefs.timeoutSec * 1000L / 3 && reloads < 2) {
                        reloads++
                        log("버튼이 안 보여 새로고침 ($reloads/2)")
                        setStatus("버튼이 안 보여서 새로고침 ($reloads/2)…")
                        phase = Phase.LOADING; lastLoadAt = SystemClock.elapsedRealtime()
                        web.reload()
                    } else {
                        setStatus("버튼 찾는 중… ${elapsed() / 1000}초")
                    }
                    ui.postDelayed({ tick(id) }, 350)
                }
            }
        }
    }

    /** 화면이 보일 때: 1=실제터치, 2=JS클릭, 3=실제터치 / 화면이 꺼져 있을 때: 1=JS클릭, 2=실제터치, 3=JS클릭 */
    private fun clickAttempt(r: JSONObject) {
        attempts++
        lastAttemptAt = SystemClock.elapsedRealtime()
        val visible = resumed && getSystemService(PowerManager::class.java).isInteractive
        val useJs = if (visible) attempts == 2 else attempts != 2
        if (!visible && attempts == 1) log("화면이 꺼져/가려져 있어 스크립트 클릭 먼저 시도")
        if (useJs || !r.optBoolean("hit", true)) {
            js("__NC.jsClick('main', ${cfgJson()})") { log("스크립트 클릭 실행 (시도 $attempts)") }
        } else {
            nativeTap(r)
            log("터치 실행 (시도 $attempts)")
        }
    }

    private fun verify(id: Int) {
        // 1) 확인 팝업 먼저 처리
        js("__NC.find('confirm', ${cfgJson()})") { c ->
            if (id != runId || phase == Phase.DONE) return@js
            if (c != null && c.optBoolean("found") && confirmClicks < 3) {
                confirmClicks++
                log("확인 팝업 '${c.optString("text")}' 누름")
                setStatus("확인 팝업 → '${c.optString("text")}' 누름")
                if (confirmClicks == 2) js("__NC.jsClick('confirm', ${cfgJson()})") {} else nativeTap(c)
                goneCount = 0
                ui.postDelayed({ tick(id) }, 900)
                return@js
            }
            // 2) 출동 버튼이 사라졌는지/비활성됐는지 확인
            js("__NC.find('main', ${cfgJson()})") { m ->
                if (id != runId || phase == Phase.DONE) return@js
                val now = SystemClock.elapsedRealtime()
                val snippet = m?.optString("snippet")
                when {
                    m == null -> ui.postDelayed({ tick(id) }, 500)
                    !m.optBoolean("found") || m.optBoolean("disabled") -> {
                        goneCount++
                        if (goneCount >= 3) {
                            val how = if (attempts == 2) "스크립트 클릭" else "터치"
                            finish(true, "출동하기 버튼 클릭 완료 ($how, ${attempts}회 시도)", snippet)
                        } else ui.postDelayed({ tick(id) }, 500)
                    }
                    now - lastAttemptAt > 1800 && attempts < 3 -> {
                        goneCount = 0
                        log("버튼이 그대로라 다시 시도")
                        clickAttempt(m)
                        ui.postDelayed({ tick(id) }, 700)
                    }
                    attempts >= 3 && now - lastAttemptAt > 3000 ->
                        finish(false, "버튼을 3번 눌렀지만 화면 변화가 없습니다 — 직접 확인하세요", snippet, keepOpen = true)
                    else -> ui.postDelayed({ tick(id) }, 400)
                }
            }
        }
    }

    private fun nativeTap(r: JSONObject) {
        val dpr = r.optDouble("dpr", resources.displayMetrics.density.toDouble())
        val x = (r.optDouble("x") * dpr).toFloat()
        val y = (r.optDouble("y") * dpr).toFloat()
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        web.dispatchTouchEvent(down); down.recycle()
        ui.postDelayed({
            val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
                .apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            web.dispatchTouchEvent(up); up.recycle()
        }, 70)
    }

    private fun finish(ok: Boolean, msg: String, snippet: String?, keepOpen: Boolean = true) {
        if (phase == Phase.DONE) return
        phase = Phase.DONE
        val secs = "%.1f".format(elapsed() / 1000.0)
        val head = (if (test) "[테스트] " else "") + (if (ok) "✅ " else "⚠️ ") + msg
        setStatus("$head (${secs}초)\n화면 내용: ${snippet?.take(140) ?: "-"}")
        log("$head (${secs}초) | 페이지: ${snippet?.take(200) ?: "-"}")
        status.setTextColor(if (ok) C.LIME else C.ORANGE)
        Notifier.result(this, head, "소요 ${secs}초\n${snippet?.take(300) ?: ""}")
        prefs.lastResult = "$head\n${java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.KOREA).format(java.util.Date())} · ${secs}초"
        if (AlarmPlayer.shouldRing(prefs.alarmMode, ok)) {
            log("알람 울림 (${listOf("안 울림", "성공 시", "항상")[prefs.alarmMode.coerceIn(0, 2)]})")
            AlarmPlayer.start(this)
        } else try {
            val v = getSystemService(Vibrator::class.java)
            v.vibrate(VibrationEffect.createWaveform(if (ok) longArrayOf(0, 300, 150, 300) else longArrayOf(0, 900), -1))
        } catch (_: Exception) {}
        val doneRun = runId
        ui.postDelayed({ if (doneRun == runId) try { cpuLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {} }, 30_000)
        if (!keepOpen) ui.postDelayed({ finish() }, 5000)
    }

    private fun setStatus(s: String) { status.text = s }
    private fun log(s: String) = prefs.log(s)

    override fun onDestroy() {
        runId++
        AlarmPlayer.listener = null
        try { cpuLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        ui.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TEST = "test"
        fun intent(ctx: Context, url: String, test: Boolean) = Intent(ctx, DispatchActivity::class.java)
            .putExtra(EXTRA_URL, url)
            .putExtra(EXTRA_TEST, test)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
