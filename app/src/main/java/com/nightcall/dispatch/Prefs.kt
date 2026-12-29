package com.nightcall.dispatch

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Prefs(context: Context) {
    private val app = context.applicationContext
    private val sp = app.getSharedPreferences("nightcall", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    var autoClick: Boolean
        get() = sp.getBoolean("autoClick", true)
        set(v) = sp.edit().putBoolean("autoClick", v).apply()

    var serviceEnabled: Boolean
        get() = sp.getBoolean("serviceEnabled", true)
        set(v) = sp.edit().putBoolean("serviceEnabled", v).apply()

    var keyword: String
        get() = sp.getString("keyword", "출동 요청")!!
        set(v) = sp.edit().putString("keyword", v).apply()

    var urlPrefix: String
        get() = sp.getString("urlPrefix", "https://nc.skons.co.kr")!!
        set(v) = sp.edit().putString("urlPrefix", v).apply()

    var buttonTexts: String
        get() = sp.getString("buttonTexts", "출동하기")!!
        set(v) = sp.edit().putString("buttonTexts", v).apply()

    var confirmTexts: String
        get() = sp.getString("confirmTexts", "확인,예,네")!!
        set(v) = sp.edit().putString("confirmTexts", v).apply()

    var senderFilter: String
        get() = sp.getString("senderFilter", "")!!
        set(v) = sp.edit().putString("senderFilter", v).apply()

    var timeoutSec: Int
        get() = sp.getInt("timeoutSec", 60)
        set(v) = sp.edit().putInt("timeoutSec", v).apply()

    /** 버튼이 보인 뒤 누르기까지 대기 (초, 최소~최대 무작위) */
    var clickDelayMin: Float
        get() = sp.getFloat("clickDelayMin", 0f)
        set(v) = sp.edit().putFloat("clickDelayMin", v).apply()

    var clickDelayMax: Float
        get() = sp.getFloat("clickDelayMax", 0f)
        set(v) = sp.edit().putFloat("clickDelayMax", v).apply()

    /** 0=안 울림, 1=출동 성공 시, 2=항상(마감/실패 포함) */
    var alarmMode: Int
        get() = sp.getInt("alarmMode", AlarmPlayer.MODE_ALWAYS)
        set(v) = sp.edit().putInt("alarmMode", v).apply()

    var alarmSound: String
        get() = sp.getString("alarmSound", "")!!
        set(v) = sp.edit().putString("alarmSound", v).apply()

    var alarmMaxVolume: Boolean
        get() = sp.getBoolean("alarmMaxVolume", true)
        set(v) = sp.edit().putBoolean("alarmMaxVolume", v).apply()

    /** 0 = 끌 때까지 계속 */
    var alarmDurationSec: Int
        get() = sp.getInt("alarmDurationSec", 60)
        set(v) = sp.edit().putInt("alarmDurationSec", v).apply()

    var lastResult: String
        get() = sp.getString("lastResult", "")!!
        set(v) = sp.edit().putString("lastResult", v).apply()

    /** 0 = 앱 화면(잠금화면 위), 1 = 브라우저(크롬/삼성인터넷, 잠금 풀려있을 때) */
    var openMode: Int
        get() = sp.getInt("openMode", 0)
        set(v) = sp.edit().putInt("openMode", v).apply()

    var browserPkg: String
        get() = sp.getString("browserPkg", BrowserDispatch.CHROME)!!
        set(v) = sp.edit().putString("browserPkg", v).apply()

    /** 야간 대기 모드 켜져 있는지 */
    var nightActive: Boolean
        get() = sp.getBoolean("nightActive", false)
        set(v) = sp.edit().putBoolean("nightActive", v).commit().let { }

    /** 야간모드 진입 전 화면 밝기 (-1 = 저장 안 함) */
    var savedBrightness: Int
        get() = sp.getInt("savedBrightness", -1)
        set(v) = sp.edit().putInt("savedBrightness", v).commit().let { }

    var savedBrightnessMode: Int
        get() = sp.getInt("savedBrightnessMode", -1)
        set(v) = sp.edit().putInt("savedBrightnessMode", v).commit().let { }

    // ---- ARS 예보 (Teams 방 글 감지) ----
    var forecastEnabled: Boolean
        get() = sp.getBoolean("forecastEnabled", true)
        set(v) = sp.edit().putBoolean("forecastEnabled", v).apply()

    /** Teams 방 이름 (일부만 있어도 됨, 비우면 모든 방) */
    var forecastRoom: String
        get() = sp.getString("forecastRoom", "")!!
        set(v) = sp.edit().putString("forecastRoom", v).apply()

    /** 예보로 볼 문구 (쉼표 구분, 띄어쓰기·대소문자 무시) */
    var forecastWords: String
        get() = sp.getString("forecastWords", "ARS 발송,ARS Call,ARS 콜,ARS 진행")!!
        set(v) = sp.edit().putString("forecastWords", v).apply()

    var forecastSound: Boolean
        get() = sp.getBoolean("forecastSound", true)
        set(v) = sp.edit().putBoolean("forecastSound", v).apply()

    /** 야간 대기 모드 + 브라우저 방식일 때 크롬을 미리 띄워 둠 */
    var forecastWarm: Boolean
        get() = sp.getBoolean("forecastWarm", true)
        set(v) = sp.edit().putBoolean("forecastWarm", v).apply()

    var lastForecastAt: Long
        get() = sp.getLong("lastForecastAt", 0)
        set(v) = sp.edit().putLong("lastForecastAt", v).apply()

    var lastForecastText: String
        get() = sp.getString("lastForecastText", "")!!
        set(v) = sp.edit().putString("lastForecastText", v).apply()

    /** 마지막으로 출동 문자를 처리한 시각 (예보가 문자보다 늦게 올라온 경우 무시용) */
    var lastDispatchAt: Long
        get() = sp.getLong("lastDispatchAt", 0)
        set(v) = sp.edit().putLong("lastDispatchAt", v).apply()

    /** 설치 가이드를 끝까지 본 버전 (SetupActivity.GUIDE_VERSION 보다 작으면 첫 실행 때 자동으로 띄움) */
    var guideSeen: Int
        get() = sp.getInt("guideSeen", 0)
        set(v) = sp.edit().putInt("guideSeen", v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0)
        set(v) = sp.edit().putLong("lastUpdateCheck", v).apply()

    fun rules() = MessageParser.Rules(keyword, urlPrefix, senderFilter)

    fun list(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** 같은 링크를 10분 안에 두 번 처리하지 않기. 새 링크면 true */
    fun markProcessed(url: String, now: Long = System.currentTimeMillis()): Boolean = synchronized(LOCK) {
        val obj = try { JSONObject(sp.getString("processed", "{}")!!) } catch (e: Exception) { JSONObject() }
        val prev = obj.optLong(url, 0)
        if (prev != 0L && now - prev < 10 * 60 * 1000) return false
        obj.put(url, now)
        // 오래된 항목 정리
        val keys = obj.keys().asSequence().toList()
        for (k in keys) if (now - obj.optLong(k) > 3L * 24 * 3600 * 1000) obj.remove(k)
        sp.edit().putString("processed", obj.toString()).commit()
        true
    }

    fun log(msg: String) = synchronized(LOCK) {
        val f = File(app.filesDir, "log.txt")
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date())
        val lines = (if (f.exists()) f.readLines() else emptyList()).takeLast(300) + "$ts  $msg"
        f.writeText(lines.joinToString("\n"))
        android.util.Log.i("NightCall", msg)
    }

    fun logs(): List<String> = synchronized(LOCK) {
        val f = File(app.filesDir, "log.txt")
        if (f.exists()) f.readLines().reversed() else emptyList()
    }

    fun clearLogs() = synchronized(LOCK) { File(app.filesDir, "log.txt").delete() }

    companion object { private val LOCK = Any() }
}
