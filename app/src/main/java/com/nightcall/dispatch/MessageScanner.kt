package com.nightcall.dispatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri

/** 문자 저장소(SMS/MMS)에서 최근 수신 문자를 읽어 출동 문자인지 검사 */
object MessageScanner {
    private const val WINDOW_MS = 3 * 60 * 1000L

    fun canRead(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** @return 이번 검사로 실행한 출동 수 */
    @Synchronized
    fun scanRecent(ctx: Context, source: String): Int {
        if (!canRead(ctx)) return 0
        var launched = 0
        val since = System.currentTimeMillis() - WINDOW_MS
        try { launched += scanSms(ctx, since, source) } catch (e: Exception) { Prefs(ctx).log("SMS 저장소 읽기 오류: ${e.message}") }
        try { launched += scanMms(ctx, since, source) } catch (e: Exception) { Prefs(ctx).log("MMS 저장소 읽기 오류: ${e.message}") }
        return launched
    }

    private fun scanSms(ctx: Context, since: Long, source: String): Int {
        var n = 0
        ctx.contentResolver.query(
            Uri.parse("content://sms/inbox"), arrayOf("_id", "address", "body", "date"),
            "date > ?", arrayOf(since.toString()), "date DESC"
        )?.use { c ->
            var count = 0
            while (c.moveToNext() && count++ < 20) {
                if (DispatchLauncher.handleMessage(ctx, c.getString(1), c.getString(2), "$source/SMS저장소")) n++
            }
        }
        return n
    }

    private fun scanMms(ctx: Context, since: Long, source: String): Int {
        var n = 0
        ctx.contentResolver.query(
            Uri.parse("content://mms/inbox"), arrayOf("_id", "date"),
            "date > ?", arrayOf((since / 1000).toString()), "date DESC"
        )?.use { c ->
            var count = 0
            while (c.moveToNext() && count++ < 20) {
                val id = c.getLong(0)
                val text = mmsText(ctx, id)
                if (text.isBlank()) continue
                if (DispatchLauncher.handleMessage(ctx, mmsSender(ctx, id), text, "$source/MMS저장소")) n++
            }
        }
        return n
    }

    private fun mmsText(ctx: Context, id: Long): String {
        val sb = StringBuilder()
        ctx.contentResolver.query(
            Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text", "_data"),
            "mid = ?", arrayOf(id.toString()), null
        )?.use { c ->
            while (c.moveToNext()) {
                val ct = c.getString(1) ?: continue
                if (ct != "text/plain") continue
                val partId = c.getLong(0)
                val data = c.getString(3)
                val text = if (data != null) {
                    try {
                        ctx.contentResolver.openInputStream(Uri.parse("content://mms/part/$partId"))
                            ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                    } catch (e: Exception) { "" }
                } else c.getString(2) ?: ""
                sb.append(text).append('\n')
            }
        }
        return sb.toString()
    }

    private fun mmsSender(ctx: Context, id: Long): String? {
        ctx.contentResolver.query(
            Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), "type = 137", null, null
        )?.use { c -> if (c.moveToFirst()) return c.getString(0) }
        return null
    }
}
