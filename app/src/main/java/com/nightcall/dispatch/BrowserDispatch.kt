package com.nightcall.dispatch

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Browser
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 브라우저 모드 출동: 크롬/삼성인터넷으로 링크를 열고 접근성 서비스로 버튼을 누른다.
 * 순서는 앱 화면 모드와 같음: 찾기 → (대기시간) → 실제터치 → 클릭 → 실제터치, 확인 팝업 자동 승인.
 */
/** 브라우저 화면 읽기/누르기 (실제: 접근성 서비스, 테스트: 가짜) */
interface BrowserDriver {
    fun roots(pkg: String): List<UiNode>
    fun tap(r: android.graphics.Rect, done: (Boolean) -> Unit)
    fun click(n: UiNode): Boolean
    fun showOnScreen(n: UiNode)
    /** 이 위치를 다른 화면(전화 수신, 알림 팝업 등)이 덮고 있으면 그 화면 이름, 아니면 null */
    fun coveredBy(pkg: String, r: android.graphics.Rect): String? = null
}

class A11yDriver(private val svc: BrowserA11yService) : BrowserDriver {
    override fun roots(pkg: String) = svc.browserRoots(pkg)
    override fun tap(r: android.graphics.Rect, done: (Boolean) -> Unit) = svc.tap(r, done)
    override fun click(n: UiNode) = (n as? A11yNode)?.info?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
    override fun coveredBy(pkg: String, r: android.graphics.Rect) = svc.coveredBy(pkg, r)
    override fun showOnScreen(n: UiNode) {
        (n as? A11yNode)?.info?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
    }
}

object BrowserDispatch {
    /** 테스트에서 주입 */
    @Volatile var driverOverride: BrowserDriver? = null
    fun driver(): BrowserDriver? = driverOverride ?: BrowserA11yService.instance?.let { A11yDriver(it) }

    const val CHROME = "com.android.chrome"
    const val SAMSUNG = "com.sec.android.app.sbrowser"

    private val ui = Handler(Looper.getMainLooper())
    @Volatile var active = false
        private set

    private lateinit var app: Context
    private lateinit var prefs: Prefs
    private var url = ""
    private var pkg = CHROME
    private var test = false
    private var startedAt = 0L
    private var clickAt = 0L
    private var attempts = 0
    private var lastAttemptAt = 0L
    private var goneCount = 0
    private var confirmClicks = 0
    private var verifying = false
    private var sawWeb = false
    private var confirmBefore: Set<String> = emptySet()
    private var pageBefore = ""
    private var firstWebAt = 0L
    private var hiddenSince = 0L
    private var noWindowSince = 0L
    private var windowSeen = false
    private var noted = HashSet<String>()
    private var oldConfirmTried = false
    private var lastSnippet = ""
    private var runId = 0
    private var tickPending = false
    private var screenLock: PowerManager.WakeLock? = null

    fun installed(ctx: Context, pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    fun browserName(pkg: String) = if (pkg == SAMSUNG) "삼성 인터넷" else "크롬"

    /** 브라우저 모드를 쓸 수 있으면 null, 아니면 이유 */
    fun unavailableReason(ctx: Context): String? {
        val p = Prefs(ctx)
        if (p.openMode != 1) return "앱 화면 모드"
        if (ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return "화면이 잠겨 있음"
        if (driverOverride == null && (!BrowserA11yService.isEnabled(ctx) || BrowserA11yService.instance == null)) return "접근성 권한 꺼짐"
        if (!installed(ctx, p.browserPkg)) return "${browserName(p.browserPkg)} 미설치"
        return null
    }

    fun start(ctx: Context, link: String, isTest: Boolean) {
        app = ctx.applicationContext
        prefs = Prefs(app)
        pkg = prefs.browserPkg
        test = isTest
        url = if (isTest) LocalTestServer.start(app.assets.open("test_dispatch.html").bufferedReader().use { it.readText() }) else link
        runId++
        active = true
        startedAt = SystemClock.elapsedRealtime()
        clickAt = 0; attempts = 0; lastAttemptAt = 0; goneCount = 0; confirmClicks = 0
        verifying = false; sawWeb = false; confirmBefore = emptySet(); lastSnippet = ""
        pageBefore = ""; oldConfirmTried = false; firstWebAt = 0; hiddenSince = 0; noWindowSince = 0; windowSeen = false; noted = HashSet()
        prefs.log("${browserName(pkg)}로 출동 페이지 열기 → $url")
        try {
            screenLock?.let { if (it.isHeld) it.release() }
            @Suppress("DEPRECATION")
            screenLock = app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "nightcall:browserScreen").apply { acquire(5 * 60 * 1000L) }
        } catch (_: Exception) {}
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Browser.EXTRA_APPLICATION_ID, app.packageName) // 같은 탭 재사용
        }
        try {
            app.startActivity(i)
        } catch (e: Exception) {
            prefs.log("${browserName(pkg)} 열기 실패: ${e.message} → 앱 화면으로 전환")
            active = false
            DispatchLauncher.launchInApp(app, link, isTest)
            return
        }
        val id = runId
        ui.postDelayed({ tick(id) }, 400)
    }

    /** 화면 변화 이벤트 → 빨리 한번 더 확인 */
    fun poke() {
        if (tickPending || !active) return
        tickPending = true
        val id = runId
        ui.postDelayed({ tickPending = false; tick(id, fromPoke = true) }, 120)
    }

    private fun elapsed() = SystemClock.elapsedRealtime() - startedAt
    private fun list(s: String) = prefs.list(s)

    private fun schedule(id: Int, ms: Long) = ui.postDelayed({ tick(id) }, ms)

    private fun tick(id: Int, fromPoke: Boolean = false) {
        if (id != runId || !active) return
        val svc = driver()
        if (svc == null) { done(false, "접근성 서비스가 꺼져 있습니다"); return }
        val timeout = prefs.timeoutSec * 1000L + (prefs.clickDelayMax * 1000).toLong()
        val roots = svc.roots(pkg)
        // 브라우저 창이 화면에서 사라짐 (전화 수신·통화 화면이 전체를 덮는 경우 등) → 화면과 상관없이 누르는 앱 화면으로
        val nowMs = SystemClock.elapsedRealtime()
        if (roots.isEmpty()) {
            if (noWindowSince == 0L) noWindowSince = nowMs
            val call = DispatchLauncher.callState(app)
            val limit = when {
                call != null -> if (windowSeen) CALL_HIDDEN_MS else CALL_HIDDEN_MS + 1500
                windowSeen -> NO_WINDOW_MS
                else -> NO_WINDOW_FIRST_MS // 크롬 처음 켜지는 시간
            }
            if (nowMs - noWindowSince > limit) {
                prefs.log("[${browserName(pkg)}] ${call?.let { "$it 화면에 가려 " } ?: ""}${browserName(pkg)} 화면을 읽을 수 없음 (${nowMs - noWindowSince}ms" +
                    "${if (attempts > 0) ", 버튼 ${attempts}회 누른 뒤" else ""}) → 앱 화면으로 이어서 처리")
                active = false
                DispatchLauncher.launchInApp(app, if (test) MainActivity.TEST_URL else url, test)
                return
            }
        } else { noWindowSince = 0; windowSeen = true }
        if (roots.isNotEmpty() && NodeMatcher.hasWebContent(roots)) {
            sawWeb = true
            lastSnippet = NodeMatcher.pageText(roots).take(300)
            if (firstWebAt == 0L) {
                firstWebAt = SystemClock.elapsedRealtime()
                prefs.log("[${browserName(pkg)}] 페이지 읽음 (${elapsed()}ms) · 후보: ${NodeMatcher.describeCandidates(roots, list(prefs.buttonTexts))}")
            }
        }
        if (elapsed() > timeout) {
            when {
                !sawWeb -> {
                    prefs.log("${browserName(pkg)}에서 페이지를 읽지 못함 → 앱 화면으로 다시 시도")
                    active = false
                    DispatchLauncher.launchInApp(app, if (test) MainActivity.TEST_URL else url, test)
                }
                NodeMatcher.isClosed(lastSnippet) -> done(false, "이미 마감된 출동입니다 (버튼 없음)")
                verifying -> done(false, "버튼을 눌렀지만 화면 변화가 없습니다 — 직접 확인하세요")
                else -> {
                    prefs.log("[${browserName(pkg)}] 못 찾음 · 후보: ${NodeMatcher.describeCandidates(roots, list(prefs.buttonTexts))}")
                    done(false, "시간 초과: 버튼을 찾지 못했습니다")
                }
            }
            return
        }
        if (verifying) { verify(id, svc, roots); return }

        val hit = NodeMatcher.findMain(roots, list(prefs.buttonTexts))
        val now = SystemClock.elapsedRealtime()
        val visible = hit != null && hit.node.isVisible && hit.clickTarget.isVisible
        if (hit != null && !visible) { if (hiddenSince == 0L) hiddenSince = now } else hiddenSince = 0
        // 화면 밖인데 스크롤로도 안 보이면 1.5초 뒤 '클릭 동작'으로 바로 누름 (화면에 안 보여도 됨)
        val clickHidden = hit != null && !visible && hiddenSince > 0 && now - hiddenSince > 1500
        when {
            hit != null && hit.clickTarget.isEnabled && !visible && !clickHidden -> {
                note("hidden", "[${browserName(pkg)}] 버튼 '${hit.text}'이 화면 밖 → 스크롤")
                svc.showOnScreen(hit.clickTarget)
                if (!fromPoke) schedule(id, 300)
            }
            hit != null && hit.clickTarget.isEnabled -> {
                if (!prefs.autoClick && !test) { done(true, "출동 버튼을 찾았습니다 (자동 클릭 꺼짐 — 직접 눌러주세요)"); return }
                if (clickAt == 0L) {
                    val d = ClickTiming.pickDelayMs(prefs.clickDelayMin, prefs.clickDelayMax)
                    clickAt = now + d
                    prefs.log("[${browserName(pkg)}] 버튼 발견 '${hit.text}' (${elapsed()}ms)" + if (d > 0) " → %.1f초 후 누름".format(d / 1000.0) else "")
                }
                if (now < clickAt) { if (!fromPoke) schedule(id, minOf(clickAt - now, 200L)); return }
                confirmBefore = NodeMatcher.confirmKeys(roots, list(prefs.confirmTexts), list(prefs.buttonTexts))
                pageBefore = NodeMatcher.pageText(roots)
                if (clickHidden) {
                    attempts = 1; lastAttemptAt = now
                    val ok = svc.click(hit.clickTarget)
                    prefs.log("[${browserName(pkg)}] 화면 밖 버튼 클릭 동작 (${if (ok) "성공" else "실패"})")
                } else attempt(svc, hit)
                verifying = true
                schedule(id, 450)
            }
            hit != null -> {
                note("disabled", "[${browserName(pkg)}] 버튼 '${hit.text}' 비활성 상태 — 눌릴 때까지 기다림")
                if (!fromPoke) schedule(id, 250)
            }
            else -> {
                if (sawWeb && NodeMatcher.isClosed(lastSnippet) && elapsed() > 5000) { done(false, "이미 마감된 출동입니다"); return }
                // 크롬 화면 정보로는 버튼을 못 찾을 때: 페이지 내부(DOM)를 직접 보는 앱 화면으로 다시 시도
                if (firstWebAt > 0 && now - firstWebAt > APP_FALLBACK_MS && !NodeMatcher.isClosed(lastSnippet)) {
                    prefs.log("[${browserName(pkg)}] 버튼을 못 찾음 · 후보: ${NodeMatcher.describeCandidates(roots, list(prefs.buttonTexts))}")
                    prefs.log("${browserName(pkg)}에서 버튼을 못 찾아 앱 화면으로 다시 시도")
                    active = false
                    try { screenLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
                    DispatchLauncher.launchInApp(app, if (test) MainActivity.TEST_URL else url, test)
                    return
                }
                if (!fromPoke) schedule(id, 250)
            }
        }
    }

    /** 같은 상황은 기록에 한 번만 */
    private fun note(key: String, msg: String) { if (noted.add(key)) prefs.log(msg) }

    /** 페이지를 읽었는데 이 시간 안에 버튼을 못 찾으면 앱 화면으로 다시 시도 */
    const val APP_FALLBACK_MS = 6000L
    /** 전화 화면 때문에 브라우저가 안 보일 때 앱 화면으로 넘어가기까지 */
    const val CALL_HIDDEN_MS = 1200L
    const val NO_WINDOW_MS = 3000L
    const val NO_WINDOW_FIRST_MS = 8000L

    /** 1=실제터치, 2=노드 클릭, 3=실제터치 */
    private fun attempt(svc: BrowserDriver, hit: NodeMatcher.Hit) {
        attempts++
        lastAttemptAt = SystemClock.elapsedRealtime()
        val node = hit.clickTarget
        if (attempts == 2) {
            val ok = svc.click(node)
            prefs.log("[${browserName(pkg)}] 클릭 동작 (시도 $attempts, ${if (ok) "성공" else "실패"})")
        } else {
            val cover = svc.coveredBy(pkg, node.bounds)
            if (cover != null) {
                // 전화 수신 화면 등이 버튼을 가리면 터치가 그 화면에 닿음 → 화면 위치와 상관없는 클릭 동작으로
                val ok = svc.click(node)
                prefs.log("[${browserName(pkg)}] '$cover' 화면이 가려서 클릭 동작으로 누름 (시도 $attempts, ${if (ok) "성공" else "실패"})")
            } else svc.tap(node.bounds) { ok -> prefs.log("[${browserName(pkg)}] 터치 (시도 $attempts${if (ok) "" else ", 취소됨"})") }
        }
    }

    private fun verify(id: Int, svc: BrowserDriver, roots: List<UiNode>) {
        val now = SystemClock.elapsedRealtime()
        val confirmWords = list(prefs.confirmTexts)
        // 1) 새로 뜬 확인 팝업 (브라우저 confirm 창 / 페이지 팝업의 예·네·확인 / 팝업 안 2차 '출동하기')
        var c = if (confirmClicks < 3) NodeMatcher.findConfirm(roots, confirmWords, confirmBefore,
            if (confirmClicks == 0) list(prefs.buttonTexts) else emptyList()) else null
        // 2) 1초 넘게 아무 팝업이 안 보이면: 클릭 전부터 (숨겨진 채) 있던 예·네·확인 도 한 번 눌러봄
        if (c == null && confirmClicks == 0 && !oldConfirmTried && now - lastAttemptAt > 1100) {
            c = NodeMatcher.findConfirm(roots, confirmWords, confirmBefore, allowBefore = true)
            if (c != null) oldConfirmTried = true
        }
        if (c != null) {
            confirmClicks++
            prefs.log("[${browserName(pkg)}] 확인 팝업 '${c.text}' 누름")
            val cover = svc.coveredBy(pkg, c.clickTarget.bounds)
            if (cover != null) prefs.log("[${browserName(pkg)}] '$cover' 화면이 가려서 확인도 클릭 동작으로")
            if (confirmClicks == 2 || cover != null) svc.click(c.clickTarget) else svc.tap(c.clickTarget.bounds) {}
            goneCount = 0
            lastAttemptAt = now
            schedule(id, 700); return
        }
        if (roots.isNotEmpty() && NodeMatcher.newSuccess(pageBefore, NodeMatcher.pageText(roots))) {
            done(true, "출동하기 버튼 클릭 완료 (${browserName(pkg)}, ${attempts}회 시도)"); return
        }
        val m = NodeMatcher.findMain(roots, list(prefs.buttonTexts))
        // 버튼이 사라져도 확인 팝업이 늦게 뜰 수 있으니 확인 단계 전이면 4초까지 기다림
        val needGone = if (confirmClicks > 0) 3 else 8
        when {
            roots.isEmpty() -> schedule(id, 400)
            m == null || !m.clickTarget.isEnabled -> {
                if (++goneCount >= needGone) done(true, "출동하기 버튼 클릭 완료 (${browserName(pkg)}, ${attempts}회 시도)")
                else schedule(id, 500)
            }
            now - lastAttemptAt > 1800 && attempts < 3 && confirmClicks == 0 -> { goneCount = 0; attempt(svc, m); schedule(id, 600) }
            confirmClicks > 0 && now - lastAttemptAt > 3500 ->
                if (NodeMatcher.pageText(roots) != pageBefore) done(true, "출동하기 + 확인 클릭 완료 (${browserName(pkg)})")
                else done(false, "확인을 눌렀지만 화면 변화가 없습니다 — 직접 확인하세요")
            attempts >= 3 && now - lastAttemptAt > 3500 ->
                done(false, "버튼을 3번 눌렀지만 화면 변화가 없습니다 — 직접 확인하세요")
            else -> schedule(id, 350)
        }
    }

    private fun done(ok: Boolean, msg: String) {
        if (!active) return
        active = false
        runId++
        try { screenLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        ResultReporter.report(app, ok, msg, lastSnippet, test, elapsed(), browserName(pkg))
    }
}
