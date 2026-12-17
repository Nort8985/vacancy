package com.nort8985.obhod

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Network self-check. It answers the only question that matters before choosing a tool:
 * is the blocking DPI based (TCP connects, but TLS to some SNI is reset) or is it an
 * IP/host whitelist (nothing connects at all)?
 */
object Diagnostics {

    class Result(val text: String, val verdict: String)

    private fun tcp(host: String, port: Int, timeout: Int = 4000): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeout)
            true
        }
    } catch (e: Exception) {
        false
    }

    private fun tls(host: String, port: Int = 443, sni: String = host, timeout: Int = 5000): String {
        return try {
            val plain = Socket()
            plain.connect(InetSocketAddress(host, port), timeout)
            plain.soTimeout = timeout
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(plain, sni, port, true) as SSLSocket
            ssl.startHandshake()
            val cert = ssl.session.peerCertificates.firstOrNull()?.let { "ok" } ?: "no-cert"
            ssl.close()
            cert
        } catch (e: Exception) {
            val m = e.message ?: e.javaClass.simpleName
            "FAIL: " + m.take(60)
        }
    }

    private fun dns(host: String): String = try {
        val a = InetAddress.getAllByName(host)
        if (a.isEmpty()) "нет адресов" else a.first().hostAddress ?: "?"
    } catch (e: Exception) {
        "FAIL: " + (e.message ?: "dns").take(40)
    }

    fun run(log: (String) -> Unit): Result {
        val sb = StringBuilder()
        fun line(s: String) {
            sb.append(s).append('\n')
            log(s)
        }

        line("— проверка сети —")
        line("DNS example.com: ${dns("example.com")}")
        line("DNS ya.ru: ${dns("ya.ru")}")
        line("DNS google.com: ${dns("google.com")}")

        val t1 = tcp("1.1.1.1", 443)
        val t2 = tcp("8.8.8.8", 443)
        val t3 = tcp("77.88.8.8", 443)     // яндекс dns
        line("TCP 1.1.1.1:443 — ${if (t1) "открыт" else "заблокирован"}")
        line("TCP 8.8.8.8:443 — ${if (t2) "открыт" else "заблокирован"}")
        line("TCP 77.88.8.8:443 — ${if (t3) "открыт" else "заблокирован"}")

        val g = tls("www.google.com")
        val y = tls("ya.ru")
        val c = tls("cloudflare.com")
        line("TLS www.google.com — $g")
        line("TLS ya.ru — $y")
        line("TLS cloudflare.com — $c")
        val anyTls = listOf(g, y, c).any { it == "ok" }

        val verdict = when {
            !t1 && !t2 && !t3 && !anyTls ->
                "Похоже на белый список по IP: не открывается ничего, кроме разрешённых сервисов. " +
                    "Публичные бесплатные конфиги в такой ситуации не подключатся — нужен сервер, " +
                    "спрятанный за разрешённым доменом (маскировка SNI / CDN), либо обход на уровне DPI."
            anyTls && (!t1 || !t2) ->
                "Смешанная картина: часть адресов режется по IP, HTTPS к популярным сайтам проходит. " +
                    "Помогает маскировка под разрешённый домен (VLESS+Reality, CDN)."
            anyTls ->
                "Сеть в целом открыта: TLS проходит. Если сайты всё равно не работают — это DPI по SNI, " +
                    "помогает фрагментация TLS или туннель."
            t1 || t2 || t3 ->
                "TCP проходит, TLS к популярным сайтам — нет. Классический DPI: обход без сервера " +
                    "(фрагментация) может помочь."
            else ->
                "Нет сети или проверки не прошли. Проверьте мобильный интернет."
        }
        line("")
        line(verdict)
        line("")
        line("Подсказка: кнопка «Фрагментация TLS» — лёгкая (record_fragment) или сильная " +
            "(fragment + record_fragment). Включите и переподключитесь, если TLS режется по SNI.")
        return Result(sb.toString(), verdict)
    }
}
