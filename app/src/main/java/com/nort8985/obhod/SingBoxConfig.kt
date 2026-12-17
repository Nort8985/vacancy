package com.nort8985.obhod

import org.json.JSONArray
import org.json.JSONObject

/**
 * Собирает конфиг sing-box из профиля.
 *
 * Схема соответствует sing-box 1.13.x (типизированные DNS-серверы, route.default_domain_resolver,
 * hijack-dns). Ничего платного не используется: только сам профиль и публичные DNS.
 */
object SingBoxConfig {

    const val VERSION = "1.13.21"

    /**
     * @param fragmentMode 0 — выключено; 1 — record_fragment (лёгкая, рекомендуется);
     *                     2 — fragment + record_fragment (сильная, медленнее).
     *                     Дробление TLS-рукопожатия помогает против DPI по SNI.
     */
    fun build(c: VpnConfig, fragmentMode: Int = 0): String {
        val root = JSONObject()

        root.put(
            "log", JSONObject()
                .put("level", "warn")
                .put("timestamp", true)
        )

        // DNS: через туннель (через прокси) + прямой резерв для резолва адреса сервера.
        val servers = JSONArray()
            .put(
                JSONObject()
                    .put("type", "udp")
                    .put("tag", "dns-direct")
                    .put("server", "8.8.8.8")
            )
            .put(
                JSONObject()
                    .put("type", "https")
                    .put("tag", "dns-remote")
                    .put("server", "1.1.1.1")
                    .put("detour", "proxy")
            )
        root.put(
            "dns", JSONObject()
                .put("servers", servers)
                .put("final", "dns-remote")
                .put("strategy", "prefer_ipv4")
        )

        root.put(
            "inbounds", JSONArray().put(
                JSONObject()
                    .put("type", "tun")
                    .put("tag", "tun-in")
                    .put("address", JSONArray().put("172.19.0.1/30"))
                    .put("mtu", 1500)
                    .put("auto_route", true)
                    .put("strict_route", false)
                    .put("stack", "mixed")
            )
        )

        val outbounds = JSONArray()
        outbounds.put(outbound(c, fragmentMode))
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        root.put("outbounds", outbounds)

        val rules = JSONArray()
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
            .put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))

        root.put(
            "route", JSONObject()
                .put("rules", rules)
                .put("final", "proxy")
                .put("auto_detect_interface", true)
                .put("default_domain_resolver", JSONObject().put("server", "dns-direct"))
        )

        return root.toString()
    }

    private fun outbound(c: VpnConfig, fragmentMode: Int): JSONObject {
        val o = JSONObject()
            .put("tag", "proxy")
            .put("server", c.host)
            .put("server_port", c.port)

        when (c.type) {
            "ss" -> {
                if (c.method.isEmpty()) throw IllegalArgumentException("ss-ссылка без метода шифрования")
                o.put("type", "shadowsocks")
                o.put("method", c.method)
                o.put("password", c.id)
            }

            "vmess" -> {
                if (c.id.isEmpty()) throw IllegalArgumentException("vmess-ссылка без uuid")
                o.put("type", "vmess")
                o.put("uuid", c.id)
                o.put("security", "auto")
                o.put("alter_id", 0)
                tls(c, o, c.security == "tls" || c.security == "reality", fragmentMode)
                transport(c, o)
            }

            "trojan" -> {
                if (c.id.isEmpty()) throw IllegalArgumentException("trojan-ссылка без пароля")
                o.put("type", "trojan")
                o.put("password", c.id)
                tls(c, o, true, fragmentMode)
                transport(c, o)
            }

            "vless" -> {
                if (c.id.isEmpty()) throw IllegalArgumentException("vless-ссылка без uuid")
                o.put("type", "vless")
                o.put("uuid", c.id)
                if (c.flow.isNotEmpty()) o.put("flow", c.flow)
                tls(c, o, c.security == "tls" || c.security == "reality", fragmentMode)
                transport(c, o)
            }

            else -> throw IllegalArgumentException("протокол «${c.type}» не поддерживается")
        }

        // как резолвить адрес самого сервера, если в ссылке домен
        o.put("domain_resolver", "dns-direct")
        return o
    }

    private fun tls(c: VpnConfig, o: JSONObject, enabled: Boolean, fragmentMode: Int) {
        if (!enabled) return
        val serverName = when {
            c.sni.isNotEmpty() -> c.sni
            isIp(c.host) -> ""
            else -> c.host
        }
        val t = JSONObject().put("enabled", true)
        if (serverName.isNotEmpty()) t.put("server_name", serverName)
        // uTLS маскирует отпечаток TLS под Chrome — помогает против DPI по отпечатку
        t.put(
            "utls", JSONObject()
                .put("enabled", true)
                .put("fingerprint", c.fp.ifEmpty { "chrome" })
        )
        // два способа дробления рукопожатия: TLS-записи и TCP-сегменты
        if (fragmentMode >= 1) {
            t.put("record_fragment", true)
        }
        if (fragmentMode >= 2) {
            t.put("fragment", true)
            t.put("fragment_fallback_delay", "500ms")
        }
        if (c.security == "reality") {
            if (c.pbk.isEmpty()) throw IllegalArgumentException("reality-ссылка без pbk (public key)")
            val reality = JSONObject()
                .put("enabled", true)
                .put("public_key", c.pbk)
            if (c.sid.isNotEmpty()) reality.put("short_id", c.sid)
            t.put("reality", reality)
        }
        o.put("tls", t)
    }

    private fun transport(c: VpnConfig, o: JSONObject) {
        when (c.net) {
            "ws" -> {
                val t = JSONObject()
                    .put("type", "ws")
                    .put("path", c.path.ifEmpty { "/" })
                val host = c.wsHost.ifEmpty { c.sni }
                if (host.isNotEmpty()) t.put("headers", JSONObject().put("Host", host))
                o.put("transport", t)
            }

            "grpc" -> o.put(
                "transport", JSONObject()
                    .put("type", "grpc")
                    .put("service_name", c.path)
            )

            "http", "h2" -> o.put(
                "transport", JSONObject()
                    .put("type", "http")
                    .put("host", JSONArray().put(c.wsHost.ifEmpty { c.sni }))
                    .put("path", c.path.ifEmpty { "/" })
            )
        }
    }

    private fun isIp(host: String): Boolean =
        host.matches(Regex("^[0-9.]+$")) || host.contains(":")
}
