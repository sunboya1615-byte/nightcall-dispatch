package com.nightcall.dispatch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout
    private lateinit var permBox: LinearLayout
    private lateinit var logView: TextView
    private lateinit var updateStatus: TextView
    private val ui = Handler(Looper.getMainLooper())

    private val lime = Color.rgb(198, 242, 78)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Notifier.ensureChannels(this)
        build()
        MonitorService.startIfEnabled(this)
        if (intent?.getBooleanExtra("checkUpdate", false) == true) checkUpdate(true)
        else Updater.checkInBackgroundIfDue(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("checkUpdate", false)) checkUpdate(true)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()
        refreshLog()
    }

    // ---------- UI ----------
    private fun build() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(12, 12, 12)) }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 36, 36, 80) }
        scroll.addView(col)
        setContentView(scroll)

        text("출동 자동응답", 26f, lime, bold = true)
        text("v${BuildConfig.VERSION_NAME} · '${prefs.keyword}' + ${prefs.urlPrefix} 문자가 오면 링크를 열고 '${prefs.buttonTexts}' 버튼을 누릅니다", 13f, Color.GRAY)
        text("상태: ${DispatchLauncher.deviceState(this)}", 11f, Color.DKGRAY)

        section("기본")
        switch("자동 출동 사용", prefs.enabled) {
            prefs.enabled = it
            if (it) MonitorService.startIfEnabled(this) else MonitorService.stop(this)
        }
        switch("버튼 자동 클릭 (끄면 페이지만 열어줌)", prefs.autoClick) { prefs.autoClick = it }
        switch("MMS 감시 서비스 (상단 상주 알림)", prefs.serviceEnabled) {
            prefs.serviceEnabled = it
            if (it) MonitorService.startIfEnabled(this) else MonitorService.stop(this)
        }

        section("필수 권한 / 설정  (모두 ✅ 가 되어야 함)")
        permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(permBox)

        section("테스트")
        button("① 내장 테스트 페이지로 지금 시험") {
            DispatchLauncher.launch(this, TEST_URL, test = true)
        }
        button("② 15초 후 시험 (누르고 바로 화면 끄고 기다리기)") {
            val exact = TestAlarmReceiver.schedule(this, 15)
            prefs.log("15초 후 시험 예약 (정확한 알람 ${if (exact) "O" else "X — 몇 분 늦을 수 있음"})")
            refreshLog()
            toast("15초 후 실행됩니다. 지금 화면을 끄세요.")
        }
        button("③ 가짜 출동 문자 판별 시험") { parserSelfTest() }
        val manual = edit("직접 열 링크 (https://nc.skons.co.kr/r/...)", "")
        button("④ 위 링크 직접 열기 (실제로 출동 버튼을 누름!)") {
            val u = manual.text.toString().trim()
            if (!u.startsWith("http")) toast("링크를 입력하세요") else DispatchLauncher.launch(this, u, test = false)
        }

        section("출동 누르는 시간")
        text("버튼이 화면에 보인 뒤 몇 초 기다렸다가 누를지 (0 = 즉시). 최소~최대를 다르게 하면 그 사이 무작위.", 12f, Color.GRAY)
        val dMin = edit("최소 대기 (초, 예: 0 / 1.5)", fmtSec(prefs.clickDelayMin), decimal = true)
        val dMax = edit("최대 대기 (초)", fmtSec(prefs.clickDelayMax), decimal = true)
        val delayNow = text("현재: ${ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax)}", 13f, lime)
        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(presets)
        fun applyDelay(a: Float, b: Float) {
            prefs.clickDelayMin = a; prefs.clickDelayMax = maxOf(a, b)
            dMin.setText(fmtSec(prefs.clickDelayMin)); dMax.setText(fmtSec(prefs.clickDelayMax))
            delayNow.text = "현재: ${ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax)}"
            toast("누르는 시간: ${ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax)}")
        }
        for ((label, a, b) in listOf(Triple("즉시", 0f, 0f), Triple("1초", 1f, 1f), Triple("2~4초", 2f, 4f), Triple("5초", 5f, 5f))) {
            presets.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { applyDelay(a, b) } },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        button("누르는 시간 저장") {
            val a = ClickTiming.parseSec(dMin.text.toString())
            val b = ClickTiming.parseSec(dMax.text.toString().ifBlank { dMin.text.toString() })
            if (a == null || b == null) toast("0~60 사이 숫자로 입력하세요") else applyDelay(a, b)
        }

        section("상세 설정")
        val kw = edit("문자에 들어있어야 할 문구", prefs.keyword)
        val pre = edit("링크 시작 주소", prefs.urlPrefix)
        val btn = edit("누를 버튼 글자 (쉼표로 여러개)", prefs.buttonTexts)
        val conf = edit("확인 팝업 버튼 글자 (쉼표)", prefs.confirmTexts)
        val snd = edit("발신번호 제한 (비우면 모든 번호 허용, 쉼표로 여러개)", prefs.senderFilter)
        val to = edit("버튼 찾기 최대 대기(초)", prefs.timeoutSec.toString(), number = true)
        button("설정 저장") {
            prefs.keyword = kw.text.toString().trim()
            prefs.urlPrefix = pre.text.toString().trim().ifEmpty { "https://nc.skons.co.kr" }
            prefs.buttonTexts = btn.text.toString().trim().ifEmpty { "출동하기" }
            prefs.confirmTexts = conf.text.toString().trim()
            prefs.senderFilter = snd.text.toString().trim()
            prefs.timeoutSec = (to.text.toString().toIntOrNull() ?: 60).coerceIn(10, 600)
            toast("저장됨")
        }
        button("기본값으로 되돌리기") {
            prefs.keyword = "출동 요청"; prefs.urlPrefix = "https://nc.skons.co.kr"; prefs.buttonTexts = "출동하기"
            prefs.confirmTexts = "확인,예,네"; prefs.senderFilter = ""; prefs.timeoutSec = 60
            prefs.clickDelayMin = 0f; prefs.clickDelayMax = 0f
            recreate()
        }

        section("업데이트")
        updateStatus = text("현재 버전 v${BuildConfig.VERSION_NAME} (저장소: ${BuildConfig.UPDATE_REPO})", 13f, Color.LTGRAY)
        button("업데이트 확인") { checkUpdate(true) }

        section("기록")
        button("기록 지우기") { prefs.clearLogs(); refreshLog() }
        logView = text("", 12f, Color.LTGRAY).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); setPadding(0, 8, 0, 8)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        col.addView(this)
    }

    private fun section(s: String) = text(s, 17f, Color.WHITE, bold = true).apply { setPadding(0, 40, 0, 8) }

    private fun switch(label: String, on: Boolean, f: (Boolean) -> Unit) = Switch(this).apply {
        text = label; isChecked = on; setTextColor(Color.WHITE); textSize = 15f; setPadding(0, 16, 0, 16)
        setOnCheckedChangeListener { _, c -> f(c) }
        col.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun button(label: String, parent: LinearLayout = col, f: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { f() }
        parent.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun fmtSec(f: Float) = if (f % 1f == 0f) f.toInt().toString() else f.toString()

    private fun edit(hint: String, value: String, number: Boolean = false, decimal: Boolean = false): EditText {
        text(hint, 12f, Color.GRAY)
        return EditText(this).apply {
            setText(value); setTextColor(Color.WHITE); setHintTextColor(Color.DKGRAY); this.hint = hint
            inputType = when {
                decimal -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                number -> InputType.TYPE_CLASS_NUMBER
                else -> InputType.TYPE_CLASS_TEXT
            }
            col.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------- 권한 ----------
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refreshPermissions() {
        permBox.removeAllViews()
        val smsOk = granted(Manifest.permission.RECEIVE_SMS) && granted(Manifest.permission.READ_SMS)
        permRow("문자 수신/읽기 권한", smsOk) {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_MMS), 1)
        }
        if (!smsOk) {
            permBox.addView(TextView(this).apply {
                text = "※ '허용'을 눌러도 창이 안 뜨거나 '제한된 설정'이라고 나오면: 아래 버튼 → 앱 정보 → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 다시 '허용'"
                setTextColor(Color.rgb(255, 200, 120)); textSize = 12f
            })
            permBox.addView(Button(this).apply {
                text = "앱 정보 열기 (제한된 설정 허용)"; isAllCaps = false
                setOnClickListener { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            })
        }
        if (Build.VERSION.SDK_INT >= 33) {
            permRow("알림 권한", granted(Manifest.permission.POST_NOTIFICATIONS)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
            }
        }
        permRow("다른 앱 위에 표시 (백그라운드에서 화면 띄우기)", Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            permRow("전체화면 알림 (잠금화면에서 띄우기)", Notifier.canFullScreen(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        permRow("배터리 최적화 제외 (절전 시 꺼짐 방지)", pm.isIgnoringBatteryOptimizations(packageName)) {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
    }

    private fun permRow(label: String, ok: Boolean, fix: () -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply {
            text = (if (ok) "✅ " else "❌ ") + label; setTextColor(if (ok) lime else Color.rgb(255, 120, 120)); textSize = 14f
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (!ok) row.addView(Button(this).apply { text = "허용"; setOnClickListener { fix() } })
        permBox.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissions()
        MonitorService.stop(this)
        MonitorService.startIfEnabled(this) // 권한 얻은 뒤 감시 재등록
    }

    // ---------- 기능 ----------
    private fun parserSelfTest() {
        val samples = listOf(
            "01061232188" to "출동 요청: https://nc.skons.co.kr/r/Glk9CtkGhm",
            "0212345678" to "[Web발신]\n출동 요청: https://nc.skons.co.kr/r/Abc123",
            "0261232188" to "[Web발신]\n주소 : 강원 고성군\n내용 : 종말주 중계기 스파크 확인요청",
            "0261232188" to "출동 요청: https://nc.skons.co.kr.evil.com/r/x",
        )
        val sb = StringBuilder()
        for ((from, body) in samples) {
            val r = MessageParser.extractDispatchUrl(body, from, prefs.rules())
            sb.append(if (r != null) "✅ 실행 → $r" else "⛔ 무시").append("  ←  ").append(body.replace("\n", " ").take(40)).append("\n")
        }
        prefs.log("판별 시험:\n$sb")
        refreshLog()
        toast("판별 결과를 아래 기록에서 확인하세요")
    }

    private fun checkUpdate(interactive: Boolean) {
        updateStatus.text = "확인 중…"
        Thread {
            val r = try { Updater.fetchLatest() } catch (e: Exception) { null }
            ui.post {
                when {
                    r == null -> updateStatus.text = "업데이트 정보를 가져오지 못했습니다 (현재 v${BuildConfig.VERSION_NAME})"
                    !Updater.isNewer(r) -> updateStatus.text = "최신 버전입니다 (v${BuildConfig.VERSION_NAME})"
                    else -> {
                        updateStatus.text = "새 버전 ${r.version} 다운로드 중…\n${r.notes.take(300)}"
                        if (interactive) Updater.downloadAndInstall(this, r) { s -> updateStatus.text = s }
                    }
                }
            }
        }.start()
    }

    private fun refreshLog() {
        logView.text = prefs.logs().take(80).joinToString("\n").ifEmpty { "(기록 없음)" }
    }

    companion object {
        const val TEST_URL = "file:///android_asset/test_dispatch.html"
    }
}
