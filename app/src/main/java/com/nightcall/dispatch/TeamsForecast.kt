package com.nightcall.dispatch

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Browser

/**
 * ARS 콜 예보: 관제팀이 Teams 방에 "ARS 발송하겠습니다" 를 올리면 (보통 1분 안에 출동 문자가 옴)
 * 문자보다 먼저 알아채서 → 예보 음성 알람 + 화면 켜기 + (야간 대기·브라우저 방식이면) 크롬 미리 띄우기.
 * 출동 버튼은 링크가 있어야 누를 수 있으니, 실제 출동은 기존 문자 감지가 그대로 처리.
 */
object TeamsForecast {
    const val TEAMS_PKG = "com.microsoft.teams"
    const val COOLDOWN_MS = 3 * 60 * 1000L
    const val ARMED_MS = 3 * 60 * 1000L
    private val EXCLUDES = listOf("취소", "보류")
    private val ui = Handler(Looper.getMainLooper())
    private var armedLock: PowerManager.WakeLock? = null

    private fun norm(s: String?) = s?.replace(Regex("\\s+"), "")?.lowercase() ?: ""

    /** 예보 문구가 들어 있는지 (띄어쓰기·대소문자 무시, '취소/보류' 가 같이 있으면 제외) */
    fun isForecast(message: String?, words: List<String>): Boolean {
        val m = norm(message)
        if (m.isEmpty() || EXCLUDES.any { m.contains(it) }) return false
        return words.map { norm(it) }.filter { it.isNotEmpty() }.any { m.contains(it) }
    }

    /** 방 이름 일치 (설정이 비어 있으면 모든 방) */
    fun roomMatches(candidates: List<String?>, filter: String): Boolean {
        val f = norm(filter)
        if (f.isEmpty()) return true
        return candidates.any { norm(it).contains(f) }
    }

    /** Teams 알림에서 (방 이름 후보들, 가장 최근 메시지, 그 메시지 시각) */
    data class TeamsMsg(val rooms: List<String>, val text: String, val time: Long)

    fun parse(ex: Bundle, postTime: Long): TeamsMsg? {
        val rooms = listOf(
            Notification.EXTRA_CONVERSATION_TITLE, Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG,
            Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT,
        ).mapNotNull { ex.getCharSequence(it)?.toString()?.takeIf { s -> s.isNotBlank() } }.distinct()
        @Suppress("DEPRECATION")
        val last = ex.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle
        val text = last?.getCharSequence("text")?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: return null
        val time = last?.getLong("time", 0L)?.takeIf { it > 0 } ?: postTime
        return TeamsMsg(rooms, text, time)
    }

    /** Teams 알림 하나 처리. 예보를 실행했으면 true */
    fun onTeamsNotification(ctx: Context, ex: Bundle, postTime: Long, now: Long = System.currentTimeMillis()): Boolean {
        val prefs = Prefs(ctx)
        if (!prefs.enabled || !prefs.forecastEnabled) return false
        val msg = parse(ex, postTime) ?: return false
        if (!isForecast(msg.text, prefs.list(prefs.forecastWords))) return false
        val short = msg.text.replace(Regex("\\s+"), " ").trim().take(60)
        if (!roomMatches(msg.rooms, prefs.forecastRoom)) {
            prefs.log("[Teams] 예보 문구가 있지만 다른 방이라 무시 (알림 제목: ${msg.rooms.joinToString(" / ")})")
            return false
        }
        if (now - msg.time > COOLDOWN_MS) return false                       // 예전 메시지가 다시 보인 것
        if (now - prefs.lastForecastAt < COOLDOWN_MS) return false            // 같은 건 답글/인용으로 또 뜬 것
        if (now - prefs.lastDispatchAt < COOLDOWN_MS) {
            prefs.log("[Teams] ARS 예보 글 — 출동 문자를 이미 처리해서 예보 생략")
            return false
        }
        prefs.lastForecastAt = now
        prefs.lastForecastText = short
        prefs.log("[Teams] 📢 ARS 콜 예보 감지 (${msg.rooms.firstOrNull() ?: "?"}) → \"$short\"")
        fire(ctx, short)
        return true
    }

    /** 예보 동작: 알림 + 음성 알람 + 화면 켜기/깨어 있기 + 크롬 미리 띄우기 */
    fun fire(ctx: Context, text: String, test: Boolean = false) {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        notify(app, text, test)
        if (prefs.forecastSound || test) ForecastAlarm.start(app)
        val pm = app.getSystemService(PowerManager::class.java)
        try {
            @Suppress("DEPRECATION")
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "nightcall:forecastWake")
                .acquire(10_000)
            armedLock?.let { if (it.isHeld) it.release() }
            armedLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nightcall:forecastArmed").apply { acquire(ARMED_MS) }
        } catch (_: Exception) {}
        if (!test && prefs.forecastWarm) warmBrowser(app)
    }

    /** 야간 대기 + 브라우저 방식이면 크롬을 미리 띄워 둠 (폰 안의 대기 페이지, 출동 사이트에는 접속 안 함) */
    private fun warmBrowser(app: Context) {
        val prefs = Prefs(app)
        if (prefs.openMode != 1 || !prefs.nightActive) return
        if (app.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        if (!BrowserDispatch.installed(app, prefs.browserPkg)) return
        val page = """<!doctype html><html lang="ko"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>출동 대기</title></head><body style="margin:0;background:#000;color:#aaa;font-family:sans-serif;display:flex;
            height:100vh;align-items:center;justify-content:center;flex-direction:column"><div style="font-size:22px;color:#ddd">ARS 콜 예보</div>
            <div style="margin-top:8px;font-size:14px">출동 문자를 기다리는 중</div></body></html>"""
        try {
            val url = LocalTestServer.start(page, aliveMs = ARMED_MS + 60_000)
            app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(prefs.browserPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(Browser.EXTRA_APPLICATION_ID, app.packageName) // 출동 링크가 같은 탭에 열리도록
            })
            prefs.log("[Teams] ${BrowserDispatch.browserName(prefs.browserPkg)} 미리 띄움 (출동 문자 대기)")
            val at = prefs.lastForecastAt
            // 문자가 끝내 안 오면 야간 대기 화면으로 복귀
            ui.postDelayed({
                val p = Prefs(app)
                if (p.lastForecastAt == at && p.lastDispatchAt < at && p.nightActive && !BrowserDispatch.active) {
                    p.log("[Teams] 예보 후 ${ARMED_MS / 60000}분 동안 출동 문자 없음 → 야간 대기로 복귀")
                    NightModeActivity.start(app)
                }
            }, ARMED_MS)
        } catch (e: Exception) {
            prefs.log("[Teams] 크롬 미리 띄우기 실패: ${e.message}")
        }
    }

    private fun notify(app: Context, text: String, test: Boolean) {
        val open = PendingIntent.getActivity(app, 21, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getBroadcast(app, 22, Intent(app, StopForecastReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notifier.builder(app, Notifier.CH_FORECAST)
            .setContentTitle(if (test) "📢 ARS 콜 예보 (시험)" else "📢 ARS 콜 예보 — 곧 출동 문자가 옵니다")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(ARMED_MS)
            .addAction(Notification.Action.Builder(null, "알람 끄기", stop).build())
            .build()
        try { app.getSystemService(NotificationManager::class.java).notify(Notifier.ID_FORECAST, n) } catch (_: Exception) {}
    }
}

class StopForecastReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ForecastAlarm.stop(context)
}
