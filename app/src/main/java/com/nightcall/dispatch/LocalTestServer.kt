package com.nightcall.dispatch

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException

/**
 * 브라우저(크롬) 모드 시험용: 앱 내장 테스트 페이지를 폰 안에서만 접속되는
 * http://127.0.0.1:포트/ 로 잠깐(3분) 띄운다. 외부에선 접속 불가.
 */
object LocalTestServer {
    @Volatile private var server: ServerSocket? = null
    @Volatile private var stopAt = 0L

    /** @param page 응답할 HTML. @return 접속 주소 */
    @Synchronized
    fun start(page: String, aliveMs: Long = 180_000): String {
        stopAt = System.currentTimeMillis() + aliveMs
        server?.let { if (!it.isClosed) return url(it.localPort) }
        val s = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 1000 }
        server = s
        Thread {
            val body = page.toByteArray(Charsets.UTF_8)
            while (!s.isClosed && System.currentTimeMillis() < stopAt) {
                try {
                    s.accept().use { c ->
                        c.soTimeout = 3000
                        val reader = c.getInputStream().bufferedReader()
                        val first = reader.readLine() ?: ""
                        while (true) { val l = reader.readLine() ?: break; if (l.isEmpty()) break }
                        val ok = first.startsWith("GET /test") || first.startsWith("GET / ")
                        val out = c.getOutputStream()
                        if (ok) {
                            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n" +
                                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                            out.write(body)
                        } else out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {}
            }
            try { s.close() } catch (_: Exception) {}
        }.apply { isDaemon = true; name = "nc-testserver" }.start()
        return url(s.localPort)
    }

    private fun url(port: Int) = "http://127.0.0.1:$port/test"

    fun stop() { try { server?.close() } catch (_: Exception) {}; server = null }
}
