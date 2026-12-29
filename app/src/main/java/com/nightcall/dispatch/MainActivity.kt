package com.nightcall.dispatch

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var u: Ui
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var statusPill: TextView
    private lateinit var nav: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var tab = 0
    private var updateStatus: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        u = Ui(this)
        Notifier.ensureChannels(this)
        tab = savedInstanceState?.getInt("tab") ?: 0
        buildShell()
        MonitorService.startIfEnabled(this)
        if (savedInstanceState == null && SetupActivity.shouldShow(prefs)) SetupActivity.start(this)
        if (intent?.getBooleanExtra("checkUpdate", false) == true) { tab = 1; render(); checkUpdate(true) }
        else Updater.checkInBackgroundIfDue(this)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab) }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("checkUpdate", false)) { tab = 1; render(); checkUpdate(true) }
    }

    override fun onResume() {
        super.onResume()
        render(keepScroll = true)
    }

    // ================= 뼈대: 헤더 + 내용 + 하단 탭 =================
    private fun buildShell() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }

        val header = u.row().apply { setPadding(u.dp(20), u.dp(18), u.dp(20), u.dp(10)) }
        header.addView(FrameLayout(this).apply {
            background = u.round(C.LIME, 14)
            addView(u.text("⚡", 20f, Color.BLACK).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(u.dp(42), u.dp(42)))
        val titles = u.col()
        titles.addView(u.text("출동 자동응답", 20f, C.TEXT, bold = true))
        titles.addView(u.text("NIGHTCALL AUTO · v${BuildConfig.VERSION_NAME}", 11f, C.MUTED).apply { letterSpacing = 0.1f })
        header.addView(titles, u.lp(0, WRAP_CONTENT, 1f, start = 12))
        statusPill = u.pill("", Color.BLACK, C.LIME)
        header.addView(statusPill)
        root.addView(header)

        scroll = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        content = u.col(16, 0).apply { setPadding(u.dp(16), 0, u.dp(16), u.dp(28)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        nav = u.row().apply {
            setBackgroundColor(Color.parseColor("#111111")); setPadding(u.dp(10), u.dp(8), u.dp(10), u.dp(10))
        }
        root.addView(View(this).apply { setBackgroundColor(C.STROKE) }, LinearLayout.LayoutParams(MATCH_PARENT, 1))
        root.addView(nav)
        u.fitSystemBars(root)
        setContentView(root)
        render()
    }

    private fun renderNav() {
        nav.removeAllViews()
        listOf("🏠" to "홈", "⚙️" to "설정", "📋" to "기록").forEachIndexed { i, (ic, label) ->
            val sel = i == tab
            val item = u.col().apply {
                gravity = Gravity.CENTER; setPadding(0, u.dp(6), 0, u.dp(6)); isClickable = true
                background = if (sel) u.round(C.LIME_DIM, 14) else null
                setOnClickListener { if (tab != i) { tab = i; render() } }
            }
            item.addView(u.text(ic, 18f).apply { gravity = Gravity.CENTER })
            item.addView(u.text(label, 12f, if (sel) C.LIME else C.SUB, bold = sel).apply { gravity = Gravity.CENTER })
            nav.addView(item, u.lp(0, WRAP_CONTENT, 1f, start = 4, end = 4))
        }
    }

    private fun render(keepScroll: Boolean = false) {
        val y = scroll.scrollY
        content.removeAllViews()
        updateStatus = null
        val active = prefs.enabled
        statusPill.text = if (active) "● 감시 중" else "○ 꺼짐"
        statusPill.setTextColor(if (active) Color.BLACK else C.SUB)
        statusPill.background = u.round(if (active) C.LIME else C.CARD2, 50)
        when (tab) {
            0 -> renderHome()
            1 -> renderSettings()
            else -> renderLog()
        }
        renderNav()
        if (keepScroll) scroll.post { scroll.scrollTo(0, y) } else scroll.scrollTo(0, 0)
    }

    // ================= 홈 =================
    private fun renderHome() {
        val perms = permissionItems()
        val okCount = perms.count { it.ok }

        // 메인 상태 카드
        val hero = u.card(content, bg = if (prefs.enabled) Color.parseColor("#141A0B") else C.CARD)
        hero.background = u.round(if (prefs.enabled) Color.parseColor("#141A0B") else C.CARD, 22, if (prefs.enabled) Color.parseColor("#3D4D1C") else C.STROKE)
        val top = u.row()
        val ht = u.col()
        ht.addView(u.text(if (prefs.enabled) "출동 감시 중" else "자동 출동 꺼짐", 24f, if (prefs.enabled) C.LIME else C.TEXT, bold = true))
        ht.addView(u.text(
            if (prefs.enabled) "'${prefs.keyword}' 문자가 오면 링크를 열고\n'${prefs.buttonTexts}'를 ${ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax)} 누릅니다"
            else "켜면 출동 문자를 자동으로 처리합니다", 13f, C.SUB), u.lp(top = 6))
        top.addView(ht, u.lp(0, WRAP_CONTENT, 1f))
        val sw = android.widget.Switch(this).apply {
            isChecked = prefs.enabled; scaleX = 1.2f; scaleY = 1.2f; setPadding(u.dp(8), 0, u.dp(6), 0)
            thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.LIME, Color.parseColor("#BDBDBD")))
            trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.LIME_DIM, Color.parseColor("#3A3A3A")))
            setOnCheckedChangeListener { _, c ->
                prefs.enabled = c
                if (c) MonitorService.startIfEnabled(this@MainActivity) else MonitorService.stop(this@MainActivity)
                ui.post { render(keepScroll = true) }
            }
        }
        top.addView(sw)
        hero.addView(top)

        // 요약 3칸
        val stats = u.row()
        fun stat(label: String, value: String, good: Boolean) {
            val b = u.col(12, 10).apply { background = u.round(Color.parseColor("#0F0F0F"), 14, C.STROKE) }
            b.addView(u.text(label, 11f, C.MUTED))
            b.addView(u.text(value, 14f, if (good) C.TEXT else C.ORANGE, bold = true), u.lp(top = 3))
            stats.addView(b, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        }
        stat("누르는 시간", ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax).replace(" 사이 무작위", ""), true)
        stat("알람", listOf("안 울림", "성공 시", "항상")[prefs.alarmMode.coerceIn(0, 2)], prefs.alarmMode != 0)
        stat("권한", "$okCount/${perms.size}", okCount == perms.size)
        (stats.getChildAt(2).layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        hero.addView(stats, u.lp(top = 16))

        // 야간 대기 모드
        val browserMode = prefs.openMode == 1
        val nc = u.card(content, "🌙 야간 대기 모드",
            "잘 때 켜두세요. 화면을 최저 밝기 검은 화면으로 켜둔 채 잠기지 않게 유지하다가, 출동 문자가 오면 " +
                (if (browserMode) "${BrowserDispatch.browserName(prefs.browserPkg)}으로 열어 버튼을 누릅니다." else "앱 화면으로 열어 버튼을 누릅니다."))
        nc.addView(u.primary("🌙  야간 대기 모드 시작") {
            if (!prefs.enabled) toast("먼저 자동 출동을 켜주세요") else NightModeActivity.start(this)
        }, u.lp(top = 14))
        if (!NightModeActivity.canWriteSettings(this)) {
            nc.addView(u.secondary("밝기 최저 권한 허용 (크롬 화면도 어둡게)", C.LIME) {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            }, u.lp(top = 8))
        }
        nc.addView(u.text("충전기를 꽂아두세요 · 화면을 누르면 종료 메뉴", 11.5f, C.MUTED), u.lp(top = 8))

        // 마지막 결과
        if (prefs.lastResult.isNotEmpty()) {
            val c = u.card(content, "마지막 출동")
            c.addView(u.text(prefs.lastResult, 13.5f, C.TEXT), u.lp(top = 6))
        }

        // 권한
        val pc = u.card(content)
        val ph = u.row()
        ph.addView(u.text("필수 권한", 16f, C.TEXT, bold = true), u.lp(0, WRAP_CONTENT, 1f))
        ph.addView(if (okCount == perms.size) u.pill("모두 완료", Color.BLACK, C.LIME) else u.pill("$okCount/${perms.size} 완료", C.ORANGE, Color.parseColor("#3A2A10")))
        pc.addView(ph)
        if (okCount == perms.size) {
            pc.addView(u.text("문자를 받으면 화면이 꺼져 있어도 바로 실행됩니다.", 12.5f, C.SUB), u.lp(top = 6))
        } else {
            pc.addView(u.text("모두 허용해야 화면이 꺼져 있어도 확실하게 동작합니다.", 12.5f, C.SUB), u.lp(top = 6))
            perms.forEach { p ->
                val r = u.row().apply { setPadding(0, u.dp(10), 0, u.dp(10)) }
                r.addView(u.text(if (p.ok) "✓" else "!", 14f, if (p.ok) Color.BLACK else C.RED, bold = true).apply {
                    gravity = Gravity.CENTER; background = u.round(if (p.ok) C.LIME else C.RED_DIM, 50)
                }, LinearLayout.LayoutParams(u.dp(26), u.dp(26)))
                val t = u.col()
                t.addView(u.text(p.title, 14.5f, if (p.ok) C.SUB else C.TEXT))
                if (!p.ok && p.hint != null) t.addView(u.text(p.hint, 11.5f, C.MUTED))
                r.addView(t, u.lp(0, WRAP_CONTENT, 1f, start = 12, end = 8))
                if (!p.ok) r.addView(u.secondary("허용", C.LIME) { p.fix() }.apply { setPadding(u.dp(16), u.dp(8), u.dp(16), u.dp(8)) })
                pc.addView(r)
            }
            if (perms.first().let { !it.ok } || !NotificationWatcher.isEnabled(this) || (prefs.openMode == 1 && !BrowserA11yService.isEnabled(this))) {
                pc.addView(u.text("※ 문자/알림 읽기/접근성 권한이 안 켜지거나 '제한된 설정'이 뜨면 → 아래 버튼 → 오른쪽 위 ⋮ → '제한된 설정 허용' 후 다시 허용", 11.5f, C.ORANGE), u.lp(top = 6))
                pc.addView(u.secondary("앱 정보 열기") {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }, u.lp(top = 8))
            }
        }

        pc.addView(u.secondary("📖 설치 가이드 (처음 설정 순서 보기)", C.SUB) { SetupActivity.start(this) }, u.lp(top = 10))

        // 시험
        val tc = u.card(content, "시험해보기", "실제 서버로는 아무것도 보내지 않는 앱 내장 테스트 페이지로 시험합니다.")
        tc.addView(u.primary("▶  지금 시험") { DispatchLauncher.launch(this, TEST_URL, test = true) }, u.lp(top = 14))
        val tr = u.row()
        tr.addView(u.secondary("🌙 15초 후 시험") {
            val exact = TestAlarmReceiver.schedule(this, 15)
            prefs.log("15초 후 시험 예약 (정확한 알람 ${if (exact) "O" else "X — 몇 분 늦을 수 있음"})")
            toast("15초 후 실행됩니다. 지금 화면을 끄세요.")
        }, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        tr.addView(u.secondary("🔔 알람 소리") { alarmTest() }, u.lp(0, WRAP_CONTENT, 1f))
        tc.addView(tr, u.lp(top = 8))
        tc.addView(u.secondary("✉️ 문자 판별 시험", C.SUB) { parserSelfTest() }, u.lp(top = 8))
    }

    private data class Perm(val title: String, val ok: Boolean, val hint: String?, val fix: () -> Unit)

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun permissionItems(): List<Perm> {
        val list = ArrayList<Perm>()
        list += Perm("문자 수신/읽기", granted(Manifest.permission.RECEIVE_SMS) && granted(Manifest.permission.READ_SMS), "출동 문자 감지") {
            requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_MMS), 1)
        }
        list += Perm("문자 알림 읽기 (RCS·채팅+ 문자 감지)", NotificationWatcher.isEnabled(this), "알림 읽기 → '출동 자동응답' 켜기 (안 되면 '제한된 설정 허용')") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (Build.VERSION.SDK_INT >= 33) list += Perm("알림", granted(Manifest.permission.POST_NOTIFICATIONS), "결과 알림 · 알람 끄기 버튼") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        list += Perm("다른 앱 위에 표시", Settings.canDrawOverlays(this), "다른 앱 사용 중에도 출동 화면 띄우기") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        if (Build.VERSION.SDK_INT >= 34) list += Perm("전체화면 알림", Notifier.canFullScreen(this), "잠금화면에서 화면 켜고 띄우기") {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
        if (prefs.openMode == 1) list += Perm("접근성 (브라우저 버튼 누르기)", BrowserA11yService.isEnabled(this),
            "설치된 앱 → 출동 자동응답 켜기 (안 되면 '제한된 설정 허용')") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        val pm = getSystemService(PowerManager::class.java)
        list += Perm("배터리 최적화 제외", pm.isIgnoringBatteryOptimizations(packageName), "밤사이 감시가 꺼지지 않게") {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        return list
    }

    // ================= 설정 =================
    private fun renderSettings() {
        // 누르는 시간
        u.sectionLabel(content, "출동")
        val oc = u.card(content, "출동 페이지 여는 방식")
        val browserBox = u.col()
        u.chips(oc, listOf("앱 화면", "브라우저"), prefs.openMode.coerceIn(0, 1)) {
            prefs.openMode = it; render(true)
        }
        if (prefs.openMode == 0) {
            oc.addView(u.text("앱 안의 출동 화면으로 엽니다. 화면이 잠겨 있어도 잠금화면 위에서 동작합니다. (가장 확실)", 12.5f, C.SUB), u.lp(top = 10))
        } else {
            oc.addView(u.text("크롬/삼성 인터넷으로 열고 접근성 기능으로 버튼을 누릅니다. 화면이 잠겨 있으면 브라우저를 열 수 없어 자동으로 '앱 화면'으로 처리합니다 → 잘 때는 야간 대기 모드를 켜두세요.", 12.5f, C.SUB), u.lp(top = 10))
            val pkgs = listOf(BrowserDispatch.CHROME, BrowserDispatch.SAMSUNG)
            u.chips(browserBox, listOf("크롬", "삼성 인터넷"), pkgs.indexOf(prefs.browserPkg).coerceAtLeast(0)) {
                prefs.browserPkg = pkgs[it]
                if (!BrowserDispatch.installed(this, pkgs[it])) toast("${BrowserDispatch.browserName(pkgs[it])}이 설치되어 있지 않습니다")
            }
            val a11y = BrowserA11yService.isEnabled(this)
            val ar = u.row().apply { setPadding(0, u.dp(14), 0, 0) }
            val at = u.col()
            at.addView(u.text("접근성 권한", 15f))
            at.addView(u.text(if (a11y) "✓ 켜짐" else "꺼짐 — 브라우저 모드가 동작하지 않습니다", 12f, if (a11y) C.LIME else C.ORANGE))
            ar.addView(at, u.lp(0, WRAP_CONTENT, 1f))
            if (!a11y) ar.addView(u.secondary("켜기", C.LIME) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .apply { setPadding(u.dp(16), u.dp(8), u.dp(16), u.dp(8)) })
            browserBox.addView(ar)
            if (!a11y) browserBox.addView(u.text("접근성 → 설치된 앱 → '출동 자동응답' 켜기. 회색으로 막혀 있으면 홈의 '앱 정보 열기' → ⋮ → '제한된 설정 허용' 후 다시.", 11.5f, C.MUTED), u.lp(top = 6))
            oc.addView(browserBox)
        }
        val dc = u.card(content, "출동 누르는 시간", "버튼이 화면에 보인 뒤 얼마나 기다렸다가 누를지")
        val presets = listOf(0f to 0f, 1f to 1f, 2f to 4f, 5f to 5f)
        val cur = presets.indexOfFirst { it.first == prefs.clickDelayMin && it.second == prefs.clickDelayMax }.let { if (it < 0) 4 else it }
        val custom = u.col().apply { visibility = if (cur == 4) View.VISIBLE else View.GONE }
        u.chips(dc, listOf("즉시", "1초", "2~4초", "5초", "직접"), cur) { i ->
            if (i < 4) {
                prefs.clickDelayMin = presets[i].first; prefs.clickDelayMax = presets[i].second
                custom.visibility = View.GONE
                toast("누르는 시간: ${ClickTiming.label(prefs.clickDelayMin, prefs.clickDelayMax)}")
            } else custom.visibility = View.VISIBLE
        }
        val fr = u.row()
        val fMin = u.col(); val fMax = u.col()
        val eMin = u.field(fMin, "최소 (초)", fmtSec(prefs.clickDelayMin), "decimal")
        val eMax = u.field(fMax, "최대 (초)", fmtSec(prefs.clickDelayMax), "decimal")
        fr.addView(fMin, u.lp(0, WRAP_CONTENT, 1f, end = 8)); fr.addView(fMax, u.lp(0, WRAP_CONTENT, 1f))
        custom.addView(fr)
        custom.addView(u.text("최소와 최대를 다르게 넣으면 그 사이에서 무작위로 정합니다 (0~60초, 예: 1.5)", 11.5f, C.MUTED), u.lp(top = 6))
        custom.addView(u.secondary("저장", C.LIME) {
            val a = ClickTiming.parseSec(eMin.text.toString())
            val b = ClickTiming.parseSec(eMax.text.toString().ifBlank { eMin.text.toString() })
            if (a == null || b == null) toast("0~60 사이 숫자로 입력하세요")
            else { prefs.clickDelayMin = a; prefs.clickDelayMax = maxOf(a, b); toast("누르는 시간: ${ClickTiming.label(a, maxOf(a, b))}"); render(true) }
        }, u.lp(top = 10))
        dc.addView(custom)

        val bc = u.card(content, "동작")
        u.toggle(bc, "버튼 자동 클릭", "끄면 출동 페이지만 열어줍니다", prefs.autoClick) { prefs.autoClick = it }
        u.toggle(bc, "MMS 감시 서비스", "장문/MMS 출동 문자 감지 (상단에 상주 알림)", prefs.serviceEnabled) {
            prefs.serviceEnabled = it
            if (it) MonitorService.startIfEnabled(this) else MonitorService.stop(this)
        }

        // ARS 콜 예보 (Teams)
        u.sectionLabel(content, "ARS 콜 예보")
        val fc = u.card(content, "📢 Teams 방 글로 미리 알기",
            "관제팀이 Teams 방에 'ARS 발송하겠습니다'를 올리면 문자보다 먼저 예보 음성을 울리고 폰을 깨워 둡니다. 출동 버튼은 기존처럼 문자 링크로 누릅니다.")
        if (!BrowserDispatch.installed(this, TeamsForecast.TEAMS_PKG))
            fc.addView(u.text("⚠️ 이 폰에 Teams 앱이 없습니다", 12f, C.ORANGE), u.lp(top = 8))
        if (!NotificationWatcher.isEnabled(this))
            fc.addView(u.text("⚠️ '문자 알림 읽기' 권한이 꺼져 있어 동작하지 않습니다 (홈 → 필수 권한)", 12f, C.ORANGE), u.lp(top = 8))
        u.toggle(fc, "Teams 예보 감지", "그 방의 Teams 알림이 폰에서 켜져 있어야 합니다", prefs.forecastEnabled) { prefs.forecastEnabled = it }
        u.toggle(fc, "예보 음성 알람", "딩동댕 + '${ForecastAlarm.SPEECH}' 3번 (알람 볼륨)", prefs.forecastSound) { prefs.forecastSound = it }
        u.toggle(fc, "크롬 미리 띄우기", "야간 대기 모드 + 브라우저 방식일 때, 문자 오기 전에 크롬을 켜 둠", prefs.forecastWarm) { prefs.forecastWarm = it }
        val room = u.field(fc, "Teams 방 이름 (일부만 넣어도 됨, 비우면 모든 방)", prefs.forecastRoom, hint = "예: AOC소통방")
        val words = u.field(fc, "예보로 볼 문구 (쉼표, 띄어쓰기 무시)", prefs.forecastWords)
        val fcr = u.row()
        fcr.addView(u.primary("저장") {
            prefs.forecastRoom = room.text.toString().trim()
            prefs.forecastWords = words.text.toString().trim().ifEmpty { "ARS 발송,ARS Call,ARS 콜,ARS 진행" }
            toast("저장됨")
        }, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        fcr.addView(u.secondary("📢 예보 시험") {
            if (ForecastAlarm.isPlaying) ForecastAlarm.stop(this)
            else { TeamsForecast.fire(this, "시험: ARS 발송하겠습니다.", test = true); toast("예보 알람 시험 (알림의 '알람 끄기'로 끔)") }
        }, u.lp(0, WRAP_CONTENT, 0.8f))
        fc.addView(fcr, u.lp(top = 16))
        if (prefs.lastForecastAt > 0) fc.addView(u.text("마지막 예보: " +
            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.KOREA).format(java.util.Date(prefs.lastForecastAt)) +
            " · " + prefs.lastForecastText, 11.5f, C.MUTED), u.lp(top = 10))

        // 알람
        u.sectionLabel(content, "알람")
        val ac = u.card(content, "출동 알람", "무음·진동·방해금지 모드에서도 '알람' 볼륨으로 울립니다")
        u.chips(ac, listOf("안 울림", "성공 시", "항상"), prefs.alarmMode.coerceIn(0, 2)) { prefs.alarmMode = it }
        ac.addView(u.text("항상 = 마감·실패여도 울림", 11.5f, C.MUTED), u.lp(top = 6))
        val sr = u.row().apply { setPadding(0, u.dp(14), 0, u.dp(6)) }
        val st = u.col()
        st.addView(u.text("알람 소리", 15f))
        st.addView(u.text(AlarmPlayer.soundName(this), 12f, C.SUB))
        sr.addView(st, u.lp(0, WRAP_CONTENT, 1f))
        sr.addView(u.secondary("변경") { pickSound() }.apply { setPadding(u.dp(16), u.dp(8), u.dp(16), u.dp(8)) })
        ac.addView(u.divider(), u.lp(MATCH_PARENT, 1, top = 10)); ac.addView(sr)
        u.toggle(ac, "알람 볼륨 최대로", "울릴 때 알람 볼륨을 최대로 올렸다가 끄면 원래대로", prefs.alarmMaxVolume) { prefs.alarmMaxVolume = it }
        ac.addView(u.divider())
        ac.addView(u.text("울리는 시간", 15f), u.lp(top = 12))
        val durs = listOf(30, 60, 180, 0)
        u.chips(ac, listOf("30초", "1분", "3분", "끌 때까지"), durs.indexOf(prefs.alarmDurationSec).let { if (it < 0) 1 else it }) {
            prefs.alarmDurationSec = durs[it]
        }
        ac.addView(u.secondary("🔔 알람 시험 (5초)") { alarmTest() }, u.lp(top = 14))

        // 고급
        u.sectionLabel(content, "고급")
        val xc = u.card(content, "문자 · 버튼 조건")
        val kw = u.field(xc, "문자에 들어있어야 할 문구", prefs.keyword)
        val pre = u.field(xc, "링크 시작 주소", prefs.urlPrefix, "url")
        val btn = u.field(xc, "누를 버튼 글자 (쉼표로 여러개)", prefs.buttonTexts)
        val conf = u.field(xc, "확인 팝업 버튼 글자 (쉼표)", prefs.confirmTexts)
        val snd = u.field(xc, "발신번호 제한 (비우면 모든 번호)", prefs.senderFilter, hint = "예: 0261232188, 15880000")
        val to = u.field(xc, "버튼 찾기 최대 대기 (초)", prefs.timeoutSec.toString(), "number")
        val br = u.row()
        br.addView(u.primary("저장") {
            prefs.keyword = kw.text.toString().trim()
            prefs.urlPrefix = pre.text.toString().trim().ifEmpty { "https://nc.skons.co.kr" }
            prefs.buttonTexts = btn.text.toString().trim().ifEmpty { "출동하기" }
            prefs.confirmTexts = conf.text.toString().trim()
            prefs.senderFilter = snd.text.toString().trim()
            prefs.timeoutSec = (to.text.toString().toIntOrNull() ?: 60).coerceIn(10, 600)
            toast("저장됨")
        }, u.lp(0, WRAP_CONTENT, 1f, end = 6))
        br.addView(u.secondary("기본값") {
            prefs.keyword = "출동 요청"; prefs.urlPrefix = "https://nc.skons.co.kr"; prefs.buttonTexts = "출동하기"
            prefs.confirmTexts = "확인,예,네"; prefs.senderFilter = ""; prefs.timeoutSec = 60
            render(true); toast("기본값으로 되돌림")
        }, u.lp(0, WRAP_CONTENT, 0.6f))
        xc.addView(br, u.lp(top = 16))

        val mc = u.card(content, "링크 직접 열기", "문자 없이 출동 링크를 바로 열어 버튼을 누릅니다 (실제로 출동 신청됨!)")
        val manual = u.field(mc, "출동 링크", "", "url", "https://nc.skons.co.kr/r/...")
        mc.addView(u.secondary("열기", C.ORANGE) {
            val s = manual.text.toString().trim()
            if (!s.startsWith("http")) toast("링크를 입력하세요") else DispatchLauncher.launch(this, s, test = false)
        }, u.lp(top = 10))

        // 업데이트
        u.sectionLabel(content, "앱")
        val uc = u.card(content, "업데이트")
        updateStatus = u.text("현재 v${BuildConfig.VERSION_NAME}", 13f, C.SUB).also { uc.addView(it, u.lp(top = 6)) }
        uc.addView(u.secondary("업데이트 확인") { checkUpdate(true) }, u.lp(top = 10))
    }

    // ================= 기록 =================
    private fun renderLog() {
        val lc = u.card(content)
        val h = u.row()
        h.addView(u.text("기록", 16f, C.TEXT, bold = true), u.lp(0, WRAP_CONTENT, 1f))
        h.addView(u.secondary("지우기", C.SUB) { prefs.clearLogs(); render() }.apply { setPadding(u.dp(14), u.dp(6), u.dp(14), u.dp(6)) })
        lc.addView(h)
        lc.addView(u.text("상태: ${DispatchLauncher.deviceState(this)}", 11f, C.MUTED), u.lp(top = 8))
        val logs = prefs.logs().take(150)
        if (logs.isEmpty()) { lc.addView(u.text("(기록 없음)", 13f, C.MUTED), u.lp(top = 14)); return }
        val sb = SpannableStringBuilder()
        for (line in logs) {
            val start = sb.length
            sb.append(line).append("\n\n")
            val color = when {
                line.contains("✅") -> C.LIME
                line.contains("⚠️") || line.contains("실패") || line.contains("오류") -> C.ORANGE
                line.contains("감지") || line.contains("버튼 발견") -> Color.parseColor("#8FD3FF")
                else -> Color.parseColor("#C8C8C8")
            }
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        lc.addView(u.text(sb, 12f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }, u.lp(top = 12))
    }

    // ================= 동작 =================
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun fmtSec(f: Float) = if (f % 1f == 0f) f.toInt().toString() else f.toString()

    private fun alarmTest() {
        if (AlarmPlayer.isRinging) { AlarmPlayer.stop(this); return }
        AlarmPlayer.start(this, durationSec = 5)
        toast("5초간 알람이 울립니다 (알림의 '알람 끄기'로도 끌 수 있음)")
    }

    private fun pickSound() {
        startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "출동 알람 소리")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, AlarmPlayer.defaultSound())
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlarmPlayer.soundUri(this@MainActivity))
        }, REQ_SOUND)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SOUND && resultCode == RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            prefs.alarmSound = uri?.toString() ?: ""
            render(true)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render(true)
        MonitorService.stop(this)
        MonitorService.startIfEnabled(this) // 권한 얻은 뒤 감시 재등록
    }

    private fun parserSelfTest() {
        val samples = listOf(
            "01061232188" to "출동 요청: https://nc.skons.co.kr/r/Glk9CtkGhm",
            "0212345678" to "[Web발신]\n출동 요청: https://nc.skons.co.kr/r/Abc123",
            "0261232188" to "[Web발신]\n주소 : 강원 ○○군\n내용 : 중계기 확인요청",
            "0261232188" to "출동 요청: https://nc.skons.co.kr.evil.com/r/x",
        )
        val sb = StringBuilder()
        for ((from, body) in samples) {
            val r = MessageParser.extractDispatchUrl(body, from, prefs.rules())
            sb.append(if (r != null) "✓ 실행 → $r" else "✗ 무시").append("  ←  ").append(body.replace("\n", " ").take(36)).append("\n")
        }
        prefs.log("문자 판별 시험:\n$sb")
        tab = 2; render()
    }

    private fun checkUpdate(interactive: Boolean) {
        updateStatus?.text = "확인 중…"
        Thread {
            val r = try { Updater.fetchLatest() } catch (e: Exception) { null }
            ui.post {
                val st = updateStatus
                when {
                    r == null -> st?.text = "업데이트 정보를 가져오지 못했습니다 (현재 v${BuildConfig.VERSION_NAME})"
                    !Updater.isNewer(r) -> st?.text = "✓ 최신 버전입니다 (v${BuildConfig.VERSION_NAME})"
                    else -> {
                        st?.text = "새 버전 ${r.version} 다운로드 중…"
                        if (interactive) Updater.downloadAndInstall(this, r) { s -> updateStatus?.text = s }
                    }
                }
            }
        }.start()
    }

    companion object {
        const val TEST_URL = "file:///android_asset/test_dispatch.html"
        private const val REQ_SOUND = 11
    }
}
