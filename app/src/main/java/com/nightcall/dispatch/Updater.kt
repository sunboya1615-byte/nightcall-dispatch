package com.nightcall.dispatch

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * GitHub Releases 의 최신 버전을 확인하고 APK를 받아 설치 화면을 띄운다.
 * (항상 같은 키로 서명된 APK라서 기존 설정/권한 유지한 채 덮어쓰기 설치됨)
 */
object Updater {

    data class Release(val version: String, val apkUrl: String, val notes: String, val pageUrl: String)

    /** "v1.2.10" 같은 버전 비교. a>b 이면 양수 */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', '+')
            .map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun parseRelease(json: String): Release? {
        val o = JSONObject(json)
        val tag = o.optString("tag_name").ifEmpty { return null }
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                return Release(tag, a.optString("browser_download_url"), o.optString("body"), o.optString("html_url"))
            }
        }
        return null
    }

    fun fetchLatest(): Release? {
        val repo = BuildConfig.UPDATE_REPO
        if (repo.isBlank()) return null
        val c = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "NightCallDispatch")
        c.connectTimeout = 15000; c.readTimeout = 15000
        return try {
            if (c.responseCode != 200) null else parseRelease(c.inputStream.bufferedReader().readText())
        } finally { c.disconnect() }
    }

    fun isNewer(r: Release) = compareVersions(r.version, BuildConfig.VERSION_NAME) > 0

    /** 서비스 등에서 6시간마다 조용히 확인 → 새 버전 있으면 알림 */
    fun checkInBackgroundIfDue(ctx: Context) {
        val prefs = Prefs(ctx)
        if (System.currentTimeMillis() - prefs.lastUpdateCheck < 6 * 3600 * 1000L) return
        prefs.lastUpdateCheck = System.currentTimeMillis()
        Thread {
            try {
                val r = fetchLatest() ?: return@Thread
                if (isNewer(r)) notifyUpdate(ctx, r)
            } catch (_: Exception) {}
        }.start()
    }

    private fun notifyUpdate(ctx: Context, r: Release) {
        val pi = PendingIntent.getActivity(
            ctx, 5, Intent(ctx, MainActivity::class.java).putExtra("checkUpdate", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notifier.builder(ctx, Notifier.CH_UPDATE)
            .setContentTitle("새 버전 ${r.version} 이 있습니다")
            .setContentText("눌러서 업데이트 (현재 ${BuildConfig.VERSION_NAME})")
            .setContentIntent(pi).setAutoCancel(true).build()
        ctx.getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_UPDATE, n)
    }

    /** 다운로드 후 설치 화면 열기. 진행 상황은 onStatus 로 (메인 스레드) */
    fun downloadAndInstall(activity: Activity, r: Release, onStatus: (String) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        if (!activity.packageManager.canRequestPackageInstalls()) {
            onStatus("'출처를 알 수 없는 앱 설치' 허용 후 다시 눌러주세요")
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            )
            return
        }
        Thread {
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "nightcall-${r.version}.apk")
                var link = r.apkUrl
                var conn: HttpURLConnection
                var hops = 0
                while (true) { // 리다이렉트 직접 처리 (github → objects.githubusercontent.com)
                    conn = URL(link).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("User-Agent", "NightCallDispatch")
                    conn.connectTimeout = 20000; conn.readTimeout = 30000
                    val code = conn.responseCode
                    if (code in 300..399 && hops++ < 5) { link = conn.getHeaderField("Location"); conn.disconnect(); continue }
                    if (code != 200) throw IllegalStateException("HTTP $code")
                    break
                }
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var lastPct = -1
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            o.write(buf, 0, n); done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != lastPct && pct % 10 == 0) { lastPct = pct; main.post { onStatus("다운로드 $pct%") } }
                            }
                        }
                    }
                }
                conn.disconnect()
                val uri = androidx.core.content.FileProvider.getUriForFile(activity, "${activity.packageName}.files", out)
                main.post {
                    onStatus("설치 화면을 엽니다")
                    @Suppress("DEPRECATION")
                    activity.startActivity(Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                        data = uri
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                    })
                }
            } catch (e: Exception) {
                main.post { onStatus("업데이트 실패: ${e.message}") }
            }
        }.start()
    }

}
