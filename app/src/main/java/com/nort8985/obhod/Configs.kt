package com.nort8985.obhod

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Один профиль подключения. Приложение само только хранит профили, а туннель строит
 * sing-box (см. SingBoxConfig / TunnelService).
 */
class VpnConfig(
    val type: String,          // ss, vless, vmess, trojan
    val host: String,
    val port: Int,
    val id: String,            // password / uuid
    val sni: String,
    val tag: String,
    val method: String = "",   // ss: метод шифрования
    val flow: String = "",     // vless: xtls-rprx-vision
    val security: String = "", // tls | reality | ""
    val pbk: String = "",      // reality: public key
    val sid: String = "",      // reality: short id
    val fp: String = "",       // uTLS fingerprint
    val net: String = "",      // tcp | ws | grpc | http
    val path: String = "",
    val wsHost: String = ""
) {
    fun summary(): String {
        val kind = when (type) {
            "ss" -> "shadowsocks"
            "vless" -> "vless"
            "vmess" -> "vmess"
            "trojan" -> "trojan"
            else -> type
        }
        val extra = StringBuilder()
        if (security == "reality") extra.append(" · reality")
        else if (security == "tls") extra.append(" · tls")
        if (net.isNotEmpty() && net != "tcp") extra.append(" · ").append(net)
        return "$kind · $host:$port$extra"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("type", type).put("host", host).put("port", port)
        .put("id", id).put("sni", sni).put("tag", tag)
        .put("method", method).put("flow", flow).put("security", security)
        .put("pbk", pbk).put("sid", sid).put("fp", fp)
        .put("net", net).put("path", path).put("wsHost", wsHost)

    /** ключ для поиска дублей */
    fun uri(): String = "$type://$id@$host:$port?security=$security&sni=$sni&pbk=$pbk&sid=$sid" +
        "&net=$net&path=$path&host=$wsHost&flow=$flow#$tag"

    companion object {
        fun fromJson(o: JSONObject) = VpnConfig(
            type = o.optString("type"),
            host = o.optString("host"),
            port = o.optInt("port"),
            id = o.optString("id"),
            sni = o.optString("sni"),
            tag = o.optString("tag"),
            method = o.optString("method"),
            flow = o.optString("flow"),
            security = o.optString("security"),
            pbk = o.optString("pbk"),
            sid = o.optString("sid"),
            fp = o.optString("fp"),
            net = o.optString("net"),
            path = o.optString("path"),
            wsHost = o.optString("wsHost")
        )

        /** понимает ss://, vless://, trojan:// и vmess:// (base64 json) */
        fun parse(line: String): VpnConfig? {
            val s = line.trim()
            if (s.isEmpty() || s.startsWith("#") || s.startsWith("//")) return null
            return try {
                when {
                    s.startsWith("vmess://") -> parseVmess(s)
                    s.startsWith("ss://") -> parseSs(s)
                    s.startsWith("vless://") -> parseUriLike(s, "vless")
                    s.startsWith("trojan://") -> parseUriLike(s, "trojan")
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }

        private fun parseUriLike(s: String, type: String): VpnConfig? {
            val body = s.substringAfter("://")
            val tag = if (body.contains("#")) decode(body.substringAfter("#")) else ""
            val main = body.substringBefore("#")
            val query = if (main.contains("?")) main.substringAfter("?") else ""
            val head = main.substringBefore("?")
            val user = if (head.contains("@")) head.substringBefore("@") else ""
            val hostPort = head.substringAfter("@")
            val host = hostPort.substringBefore(":")
            val port = hostPort.substringAfter(":", "443").toIntOrNull() ?: return null
            val q = params(query)
            if (host.isEmpty() || user.isEmpty()) return null

            val security = q["security"] ?: ""
            val sni = q["sni"] ?: q["peer"] ?: q["host"] ?: ""
            return VpnConfig(
                type = type,
                host = host,
                port = port,
                id = decode(user),
                sni = sni,
                tag = tag.ifEmpty { host },
                flow = q["flow"] ?: "",
                security = security,
                pbk = q["pbk"] ?: "",
                sid = q["sid"] ?: "",
                fp = q["fp"] ?: "",
                net = q["type"] ?: "",
                path = q["path"] ?: "",
                wsHost = q["host"] ?: ""
            )
        }

        private fun parseSs(s: String): VpnConfig? {
            val body = s.substringAfter("://")
            val tag = if (body.contains("#")) decode(body.substringAfter("#")) else ""
            val main = body.substringBefore("#").substringBefore("?")
            val user: String
            val hostPort: String
            if (main.contains("@")) {
                // ss://base64(method:pass)@host:port
                user = decode(main.substringBefore("@"))
                hostPort = main.substringAfter("@")
            } else {
                // ss://base64(method:pass@host:port)
                val decoded = decodeOrNull(main) ?: return null
                user = decoded.substringBefore("@")
                hostPort = decoded.substringAfter("@")
            }
            val host = hostPort.substringBefore(":")
            val port = hostPort.substringAfter(":", "0").toIntOrNull() ?: return null
            if (host.isEmpty()) return null
            val method = user.substringBefore(":")
            val pass = user.substringAfter(":", "")
            return VpnConfig(
                type = "ss",
                host = host,
                port = port,
                id = pass,
                sni = host,
                tag = tag.ifEmpty { host },
                method = method
            )
        }

        private fun parseVmess(s: String): VpnConfig? {
            val json = decodeOrNull(s.substringAfter("://")) ?: return null
            val o = JSONObject(json)
            val host = o.optString("add")
            val port = o.optString("port").toIntOrNull() ?: return null
            if (host.isEmpty()) return null
            val net = o.optString("net")
            val tls = o.optString("tls")
            val sni = o.optString("sni").ifEmpty { o.optString("host") }.ifEmpty { host }
            return VpnConfig(
                type = "vmess",
                host = host,
                port = port,
                id = o.optString("id"),
                sni = sni,
                tag = o.optString("ps").ifEmpty { host },
                security = if (tls == "tls" || tls == "reality") tls else "",
                net = net,
                path = o.optString("path"),
                wsHost = o.optString("host")
            )
        }

        private fun params(query: String): Map<String, String> {
            val map = HashMap<String, String>()
            for (part in query.split("&")) {
                if (part.isEmpty()) continue
                val key = decode(part.substringBefore("="))
                val value = decode(part.substringAfter("=", ""))
                if (key.isNotEmpty()) map[key] = value
            }
            return map
        }

        private fun decode(s: String): String = try {
            URLDecoder.decode(s, "UTF-8")
        } catch (e: Exception) {
            s
        }

        private fun decodeOrNull(s: String): String? = try {
            var t = s.trim().replace('-', '+').replace('_', '/')
            while (t.length % 4 != 0) t += "="
            String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}

/** Профили лежат в SharedPreferences небольшим JSON-массивом. */
class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("obhod", Context.MODE_PRIVATE)

    fun all(): List<VpnConfig> {
        val raw = prefs.getString("configs", "[]") ?: "[]"
        val out = ArrayList<VpnConfig>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(VpnConfig.fromJson(arr.getJSONObject(i)))
        } catch (e: Exception) {
            // повреждённое хранилище -> начинаем с чистого листа
        }
        return out
    }

    fun save(list: List<VpnConfig>) {
        val arr = JSONArray()
        for (c in list) arr.put(c.toJson())
        prefs.edit().putString("configs", arr.toString()).apply()
    }

    fun add(c: VpnConfig) {
        val list = all().filter { it.uri() != c.uri() }.toMutableList()
        list.add(c)
        save(list)
    }

    fun remove(index: Int) {
        val list = all().toMutableList()
        if (index in list.indices) list.removeAt(index)
        save(list)
    }

    var selectedIndex: Int
        get() = prefs.getInt("selected", 0)
        set(v) = prefs.edit().putInt("selected", v).apply()

    fun selected(): VpnConfig? = all().getOrNull(selectedIndex)

    /**
     * Фрагментация TLS: 0 — выключена, 1 — record_fragment (лёгкая),
     * 2 — fragment + record_fragment (сильная). Дробление рукопожатия обходит DPI по SNI.
     */
    var fragmentMode: Int
        get() = prefs.getInt("fragment", 1)
        set(v) = prefs.edit().putInt("fragment", v).apply()

    fun fragmentModeName(): String = when (fragmentMode) {
        1 -> "лёгкая"
        2 -> "сильная"
        else -> "выключена"
    }

    var subscriptionUrl: String
        get() = prefs.getString("sub", "") ?: ""
        set(v) = prefs.edit().putString("sub", v).apply()

    /** скачивает подписку (по ссылке на строку, тело в base64 тоже поддерживается) */
    fun fetchSubscription(url: String): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "Obhod/1.2")
        val body = conn.inputStream.bufferedReader().use { it.readText() }.trim()
        val text = if (body.startsWith("ey") || !body.contains("://")) decodeBody(body) else body
        var count = 0
        for (line in text.split('\n')) {
            val c = VpnConfig.parse(line) ?: continue
            add(c)
            count++
        }
        return count
    }

    private fun decodeBody(s: String): String = try {
        String(Base64.decode(s.replace("\n", "").trim(), Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) {
        s
    }
}
