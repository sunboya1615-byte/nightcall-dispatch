package com.nightcall.dispatch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * 야간 대기 모드: 검은 화면 + 최저 밝기로 화면을 켜둔 채(잠기지 않게) 출동 문자를 기다림.
 * → 브라우저(크롬) 모드가 잠금 없이 바로 동작. 글자는 1분마다 위치를 옮겨 번인 방지.
 */
class NightModeActivity : Activity() {
    private lateinit var u: Ui
    private lateinit var prefs: Prefs
    private lateinit var box: LinearLayout
    private lateinit var clock: TextView
    private lateinit var info: TextView
    private lateinit var warn: TextView
    private lateinit var alarmBtn: TextView
    private lateinit var controls: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var lastShift = 0L
    private var userExit = false

    private val ticker = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 1000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        u = Ui(this); prefs = Prefs(this)
        if (android.os.Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = MIN_WINDOW_BRIGHTNESS }
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        box = u.col().apply { gravity = Gravity.CENTER_HORIZONTAL }
        clock = u.text("", 64f, Color.parseColor("#3A3A3A"), bold = true).apply { gravity = Gravity.CENTER }
        info = u.text("", 13f, Color.parseColor("#2E2E2E")).apply { gravity = Gravity.CENTER }
        warn = u.text("", 13f, Color.parseColor("#6B4A12")).apply { gravity = Gravity.CENTER }
        box.addView(clock); box.addView(info, u.lp(top = 6)); box.addView(warn, u.lp(top = 6))
        root.addView(box, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))

        alarmBtn = u.primary("🔔  알람 끄기") { AlarmPlayer.stop(this); refresh() }.apply { textSize = 22f; visibility = View.GONE }
        root.addView(alarmBtn, FrameLayout.LayoutParams(MATCH_PARENT, u.dp(110), Gravity.CENTER).apply { setMargins(u.dp(24), 0, u.dp(24), 0) })

        controls = u.col(20, 20).apply { visibility = View.GONE; background = u.round(C.CARD, 20, C.STROKE) }
        controls.addView(u.text("야간 대기 모드", 18f, C.TEXT, bold = true))
        controls.addView(u.text("화면을 켜둔 채 출동 문자를 기다리는 중입니다.\n충전기를 꽂아두세요.", 13f, C.SUB), u.lp(top = 6))
        controls.addView(u.primary("계속 대기") { controls.visibility = View.GONE }, u.lp(top = 16))
        controls.addView(u.secondary("야간 모드 끝내기", C.ORANGE) { userExit = true; finish() }, u.lp(top = 8))
        root.addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply { setMargins(u.dp(24), 0, u.dp(24), 0) })

        root.setOnClickListener { showControls() }
        setContentView(root)
        hideBars()

        prefs.nightActive = true
        dimSystem(this)
        prefs.log("야간 대기 모드 시작 (${if (prefs.openMode == 1) BrowserDispatch.browserName(prefs.browserPkg) + " 모드" else "앱 화면 모드"})")
        MonitorService.startIfEnabled(this)
    }

    private fun hideBars() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        }
    }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        ui.removeCallbacks(hideControls); ui.postDelayed(hideControls, 8000)
    }
    private val hideControls = Runnable { controls.visibility = View.GONE }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = showControls()

    override fun onResume() {
        super.onResume()
        hideBars(); ui.removeCallbacks(ticker); ui.post(ticker)
    }

    override fun onPause() { ui.removeCallbacks(ticker); super.onPause() }

    private fun refresh() {
        clock.text = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())
        val bat = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val plugged = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val mode = if (prefs.openMode == 1) BrowserDispatch.browserName(prefs.browserPkg) else "앱 화면"
        info.text = "출동 감시 중 · $mode" + (if (level >= 0) " · 배터리 $level%" else "") + (if (plugged) " 충전 중" else "")
        val w = ArrayList<String>()
        if (!prefs.enabled) w += "자동 출동이 꺼져 있습니다"
        if (!plugged) w += "충전기를 꽂아주세요"
        if (prefs.openMode == 1 && !BrowserA11yService.isEnabled(this)) w += "접근성 권한 꺼짐 → 앱 화면으로 처리됨"
        warn.text = w.joinToString("\n")
        warn.visibility = if (w.isEmpty()) View.GONE else View.VISIBLE
        alarmBtn.visibility = if (AlarmPlayer.isRinging) View.VISIBLE else View.GONE
        box.visibility = if (AlarmPlayer.isRinging) View.GONE else View.VISIBLE
        // 번인 방지: 1분마다 위치 이동 (가운데 기준, 화면 밖으로 안 나가게)
        val root = box.parent as View
        val maxX = ((root.width - box.width) / 2f * 0.8f).coerceAtLeast(0f)
        val maxY = ((root.height - box.height) / 2f * 0.6f).coerceAtLeast(0f)
        val now = System.currentTimeMillis()
        if (root.width > 0 && box.width > 0 && (now - lastShift > 60_000 || lastShift == 0L)) {
            lastShift = now
            box.translationX = if (maxX > 0) Random.nextFloat() * 2 * maxX - maxX else 0f
            box.translationY = if (maxY > 0) Random.nextFloat() * 2 * maxY - maxY else 0f
        }
        // 글자 길이가 바뀌어 넘칠 때 보정
        box.translationX = box.translationX.coerceIn(-maxX, maxX)
        box.translationY = box.translationY.coerceIn(-maxY, maxY)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        if (userExit || isFinishing) {
            prefs.nightActive = false
            restoreSystem(this)
            prefs.log("야간 대기 모드 종료")
        }
        super.onDestroy()
    }

    companion object {
        const val MIN_WINDOW_BRIGHTNESS = 0.01f
        private val handler = Handler(Looper.getMainLooper())

        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, NightModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        /** 출동 처리 후 15초 뒤 야간 모드 화면으로 복귀 (켜져 있을 때만) */
        fun returnLater(ctx: Context, delayMs: Long = 15_000) {
            val app = ctx.applicationContext
            if (!Prefs(app).nightActive) return
            handler.postDelayed({
                if (Prefs(app).nightActive) try {
                    app.startActivity(Intent(app, NightModeActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                } catch (_: Exception) {}
            }, delayMs)
        }

        /** 테스트용 */
        @Volatile var canWriteOverride: Boolean? = null
        fun canWriteSettings(ctx: Context) = canWriteOverride ?: Settings.System.canWrite(ctx)

        /** 시스템 밝기 최저로 (크롬 화면도 어둡게). '시스템 설정 변경' 권한 있을 때만 */
        fun dimSystem(ctx: Context) {
            if (!canWriteSettings(ctx)) return
            val p = Prefs(ctx); val cr = ctx.contentResolver
            try {
                if (p.savedBrightness < 0) {
                    p.savedBrightness = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                    p.savedBrightnessMode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                }
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 1)
            } catch (_: Exception) {}
        }

        fun restoreSystem(ctx: Context) {
            val p = Prefs(ctx)
            if (p.savedBrightness < 0 || !canWriteSettings(ctx)) return
            try {
                Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, p.savedBrightness)
                if (p.savedBrightnessMode >= 0) Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, p.savedBrightnessMode)
            } catch (_: Exception) {}
            p.savedBrightness = -1; p.savedBrightnessMode = -1
        }
    }
}
