package com.nightcall.dispatch

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * 설치 가이드: 처음 설치하면 순서대로 해야 할 설정을 한 화면에 모아 보여줌.
 * 각 단계는 실제 허용 여부를 확인해서 ✓ 표시 (돌아올 때마다 다시 확인).
 */
class SetupActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var u: Ui
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView

    /** 단계 하나. ok = null 이면 자동 확인 불가(안내만) */
    data class Step(
        val title: String,
        val level: Level,
        val ok: Boolean?,
        val why: String,
        val how: String,
        val button: String? = null,
        val action: (() -> Unit)? = null,
    )

    enum class Level(val label: String) { REQUIRED("필수"), RECOMMENDED("권장"), OPTIONAL("선택") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        u = Ui(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(C.BG) }
        val header = u.col().apply { setPadding(u.dp(20), u.dp(18), u.dp(20), u.dp(6)) }
        header.addView(u.text("📖 설치 가이드", 22f, C.TEXT, bold = true))
        header.addView(u.text("위에서부터 순서대로 '허용'을 누르세요. 설정 화면에서 돌아오면 자동으로 ✓ 표시됩니다.", 13f, C.SUB), u.lp(top = 4))
        root.addView(header)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        content = u.col().apply { setPadding(u.dp(16), 0, u.dp(16), u.dp(16)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val bottom = u.col().apply { setPadding(u.dp(16), u.dp(10), u.dp(16), u.dp(14)); setBackgroundColor(Color.parseColor("#111111")) }
        bottom.addView(u.primary("완료 — 홈으로") { done() })
        root.addView(bottom)
        u.fitSystemBars(root)
        setContentView(root)
        render()
    }

    override fun onResume() {
        super.onResume()
        render(keepScroll = true)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = done()

    private fun done() {
        prefs.guideSeen = GUIDE_VERSION
        finish()
    }

    private fun render(keepScroll: Boolean = false) {
        val y = scroll.scrollY
        content.removeAllViews()
        val list = steps(this, prefs)
        val req = list.filter { it.level == Level.REQUIRED && it.ok != null }
        val reqOk = req.count { it.ok == true }

        // 진행 상황
        val pc = u.card(content, bg = if (reqOk == req.size) Color.parseColor("#141A0B") else C.CARD)
        val pr = u.row()
        pr.addView(u.text(if (reqOk == req.size) "필수 설정 완료 🎉" else "필수 설정 $reqOk / ${req.size}", 17f,
            if (reqOk == req.size) C.LIME else C.TEXT, bold = true), u.lp(0, WRAP_CONTENT, 1f))
        pc.addView(pr)
        pc.addView(u.text(if (reqOk == req.size) "마지막으로 맨 아래 ${list.size}번에서 시험해 보세요." else "필수를 모두 켜야 화면이 꺼져 있어도 확실하게 동작합니다.", 12.5f, C.SUB), u.lp(top = 4))

        // 제한된 설정 안내 (문자 앱 알림 읽기·접근성은 직접 설치한 앱이면 막힘)
        val rc = u.card(content, bg = Color.parseColor("#2A2010"))
        rc.addView(u.text("⚠️ 먼저 알아두기: '제한된 설정'", 15f, C.ORANGE, bold = true))
        rc.addView(u.text(
            "직접 설치한 앱은 2·3번(알림 읽기, 접근성)이 회색으로 막히거나 '제한된 설정' 팝업이 뜹니다. 정상이에요.\n" +
                "① 막힌 항목을 한 번 눌러서 팝업을 띄우고 '확인'\n" +
                "② 아래 '앱 정보 열기' → 오른쪽 위 ⋮ → '제한된 설정 허용' → 지문/PIN 확인\n" +
                "③ 다시 2·3번에서 켜기\n" +
                "(⋮ 메뉴에 '제한된 설정 허용'이 없으면 ①을 먼저 해야 나타납니다)", 12.5f, C.TEXT), u.lp(top = 6))
        rc.addView(u.secondary("앱 정보 열기", C.ORANGE) { openAppInfo() }, u.lp(top = 10))

        list.forEachIndexed { i, s -> stepCard(i + 1, s) }

        if (keepScroll) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun stepCard(n: Int, s: Step) {
        val c = u.card(content)
        val top = u.row()
        val mark = when (s.ok) { true -> "✓"; false -> "$n"; null -> "$n" }
        top.addView(u.text(mark, 14f, if (s.ok == true) Color.BLACK else C.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            background = u.round(if (s.ok == true) C.LIME else C.CARD2, 50, if (s.ok == true) null else C.STROKE)
        }, LinearLayout.LayoutParams(u.dp(28), u.dp(28)))
        top.addView(u.text(s.title, 15.5f, if (s.ok == true) C.SUB else C.TEXT, bold = true), u.lp(0, WRAP_CONTENT, 1f, start = 12, end = 8))
        top.addView(when {
            s.ok == true -> u.pill("완료", Color.BLACK, C.LIME)
            s.level == Level.REQUIRED -> u.pill(s.level.label, C.RED, C.RED_DIM)
            s.level == Level.RECOMMENDED -> u.pill(s.level.label, C.ORANGE, Color.parseColor("#3A2A10"))
            else -> u.pill(s.level.label, C.SUB, C.CARD2)
        })
        c.addView(top)
        if (s.ok != true) {
            c.addView(u.text(s.why, 12.5f, C.SUB), u.lp(top = 8, start = 40))
            c.addView(u.text(s.how, 12f, C.MUTED), u.lp(top = 4, start = 40))
            if (s.button != null && s.action != null) c.addView(u.secondary(s.button, C.LIME) { s.action.invoke() }, u.lp(top = 10, start = 40))
        }
        // 열기 방식 / 마무리 단계는 고르는 칸이 따로 있음
        if (s.title.startsWith("출동 페이지 여는 방식")) {
            val box = u.col()
            u.chips(box, listOf("앱 화면", "브라우저 (크롬)"), prefs.openMode.coerceIn(0, 1)) { i ->
                prefs.openMode = i
                if (i == 1) prefs.browserPkg = BrowserDispatch.CHROME
                render(keepScroll = true)
            }
            c.addView(box, u.lp(start = 40))
        }
        if (s.title.startsWith("자동 출동 켜고 시험")) {
            val box = u.col()
            u.toggle(box, "자동 출동", if (prefs.enabled) "켜짐 — 출동 문자를 감시 중" else "꺼짐", prefs.enabled, divider = false) { on ->
                prefs.enabled = on
                if (on) MonitorService.startIfEnabled(this) else MonitorService.stop(this)
                render(keepScroll = true)
            }
            box.addView(u.primary("▶  지금 시험 (내장 테스트 페이지)") {
                DispatchLauncher.launch(this, MainActivity.TEST_URL, test = true)
            }, u.lp(top = 6))
            box.addView(u.secondary("🌙 15초 후 시험 (누르고 바로 화면 끄기)") {
                val exact = TestAlarmReceiver.schedule(this, 15)
                prefs.log("15초 후 시험 예약 (정확한 알람 ${if (exact) "O" else "X — 몇 분 늦을 수 있음"})")
                Toast.makeText(this, "15초 후 실행됩니다. 지금 화면을 끄세요.", Toast.LENGTH_SHORT).show()
            }, u.lp(top = 8))
            c.addView(box, u.lp(start = 40))
        }
    }

    private fun openAppInfo() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) MonitorService.startIfEnabled(this)
        render(keepScroll = true)
    }

    companion object {
        /** 가이드 내용이 크게 바뀌면 올림 → 업데이트 후 첫 실행 때 한 번 다시 보여줌 */
        const val GUIDE_VERSION = 1

        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, SetupActivity::class.java))

        fun shouldShow(p: Prefs) = p.guideSeen < GUIDE_VERSION

        private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

        /** 설치 후 해야 할 단계 목록 (순서 = 권장 순서). Activity 가 아니면 버튼 동작 없음 */
        fun steps(ctx: Context, prefs: Prefs): List<Step> {
            val a = ctx as? Activity
            val browser = prefs.openMode == 1
            val pkg = ctx.packageName
            fun open(i: Intent) { try { ctx.startActivity(i) } catch (e: Exception) { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
            val list = ArrayList<Step>()
            list += Step("문자 권한", Level.REQUIRED,
                granted(ctx, Manifest.permission.RECEIVE_SMS) && granted(ctx, Manifest.permission.READ_SMS),
                "일반 문자/MMS 로 오는 출동 요청을 감지합니다.",
                "허용 → 팝업에서 '허용'. 팝업 없이 막히면 위 '제한된 설정' 안내대로.", "허용") {
                a?.requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_MMS), 1)
            }
            list += Step("문자 알림 읽기", Level.REQUIRED, NotificationWatcher.isEnabled(ctx),
                "채팅+(RCS) 로 오는 출동 요청은 문자 권한으로 못 받아서, 메시지 앱 알림으로 감지합니다. Teams 'ARS 콜 예보'도 이 권한으로 동작합니다.",
                "열기 → '출동 자동응답' 켜기 → 허용. (갤럭시: 설정 → 알림 → 고급 설정 → 기기 및 앱 알림)", "열기") {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            list += Step("접근성 — 크롬에서 버튼 누르기", if (browser) Level.REQUIRED else Level.RECOMMENDED,
                BrowserA11yService.isEnabled(ctx),
                "'브라우저' 여는 방식일 때 크롬 화면의 '출동하기'를 대신 눌러줍니다. 사이트 기록에 일반 크롬 방문으로 남습니다." +
                    (if (browser) "" else " 지금은 '앱 화면' 방식이라 없어도 동작하지만 미리 켜두길 권장."),
                "열기 → '설치된 앱' → '출동 자동응답' → 사용 켜기 → 허용.\n" +
                    "※ 앱이 업데이트되거나 강제 종료되면 꺼질 수 있으니 가끔 이 화면에서 ✓ 확인.", "열기") {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            if (Build.VERSION.SDK_INT >= 33) list += Step("알림", Level.REQUIRED, granted(ctx, Manifest.permission.POST_NOTIFICATIONS),
                "출동 결과 알림과 알람 끄기 버튼을 보여줍니다.", "허용 → '허용'.", "허용") {
                a?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
            }
            list += Step("다른 앱 위에 표시", Level.REQUIRED, Settings.canDrawOverlays(ctx),
                "다른 앱을 쓰는 중에도 출동 화면/브라우저를 바로 띄웁니다.", "열기 → '출동 자동응답' 허용 켜기.", "열기") {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
            }
            if (Build.VERSION.SDK_INT >= 34) list += Step("전체화면 알림", Level.REQUIRED, Notifier.canFullScreen(ctx),
                "화면이 꺼져 있거나 잠겨 있을 때 화면을 켜고 출동 화면을 띄웁니다.", "열기 → 허용 켜기.", "열기") {
                open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg")))
            }
            val pm = ctx.getSystemService(PowerManager::class.java)
            list += Step("배터리 최적화 제외", Level.REQUIRED, pm.isIgnoringBatteryOptimizations(pkg),
                "밤새 감시가 꺼지지 않게 합니다.",
                "허용 → '허용'. 갤럭시는 추가로: 앱 정보 → 배터리 → '제한 없음', " +
                    "설정 → 배터리 → 백그라운드 사용 제한 → '절전 예외 앱'에 추가.", "허용") {
                @Suppress("BatteryLife")
                open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
            }
            list += Step("화면 밝기 조절 (시스템 설정 변경)", Level.OPTIONAL, NightModeActivity.canWriteSettings(ctx),
                "야간 대기 모드에서 크롬 화면까지 최저 밝기로 내렸다가, 끝나면 원래 밝기로 돌려놓습니다.",
                "열기 → '시스템 설정 변경 허용' 켜기.", "열기") {
                open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$pkg")))
            }
            list += Step("출동 페이지 여는 방식", Level.REQUIRED, null,
                "앱 화면: 잠금 상태에서도 가장 확실. 브라우저: 크롬으로 열어 일반 방문처럼 보임 (3번 접근성 필요, 잠금이 풀려 있어야 해서 잘 때는 야간 대기 모드).",
                "아래에서 고르세요. 나중에 설정 탭에서 바꿀 수 있습니다.")
            list += Step("자동 출동 켜고 시험", Level.REQUIRED, null,
                "켜야 문자를 감시합니다. '지금 시험'에서 버튼이 눌리고 '출동 확정'이 뜨면 정상.",
                "15초 후 시험은 누르고 바로 화면을 꺼서, 꺼진 상태에서도 화면이 켜지며 눌리는지 확인하세요. 잘 때는 홈의 🌙 야간 대기 모드.")
            return list
        }
    }
}
