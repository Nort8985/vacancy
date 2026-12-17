package com.nort8985.obhod

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * One connection profile. The app itself only stores/validates profiles and hands the
 * selected one to a tunnel core; see TunnelCore.
 */
class VpnConfig(
    val type: String,          // ss, vless, vmess, trojan
    val host: String,
    val port: Int,
    val id: String,            // password / uuid
    val sni: String,
    val tag: String
) {
    fun summary(): String = "$type · $host:$port${if (sni.isNotEmpty()) " · sni=$sni" else ""}"

    fun toJson(): JSONObject = JSONObject()
        .put("type", type).put("host", host).put("port", port)
        .put("id", id).put("sni", sni).put("tag", tag)

    fun uri(): String = when (type) {
        "vless" -> "vless://$id@$host:$port?encryption=none&security=tls&sni=$sni&type=tcp#$tag"
        "trojan" -> "trojan://$id@$host:$port?sni=$sni#$tag"
        else -> "$type://$id@$host:$port#$tag"
    }

    companion object {
        fun fromJson(o: JSONObject) = VpnConfig(
            o.optString("type"), o.optString("host"), o.optInt("port"),
            o.optString("id"), o.optString("sni"), o.optString("tag")
        )

        /** understands ss://, vless://, trojan:// and vmess:// (base64 json) */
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
            val tag = if (body.contains("#")) body.substringAfter("#") else ""
            val main = body.substringBefore("#")
            val user = if (main.contains("@")) main.substringBefore("@") else ""
            val hostPort = main.substringAfter("@").substringBefore("/")
            val query = if (main.contains("?")) main.substringAfter("?") else ""
            val host = hostPort.substringBefore(":")
            val port = hostPort.substringAfter(":", "443").toIntOrNull() ?: return null
            val sni = query.split("&").firstOrNull { it.startsWith("sni=") }?.substringAfter("=")
                ?: query.split("&").firstOrNull { it.startsWith("host=") }?.substringAfter("=")
                ?: host
            if (host.isEmpty() || user.isEmpty()) return null
            return VpnConfig(type, host, port, user, sni, tag.ifEmpty { host })
        }

        private fun parseSs(s: String): VpnConfig? {
            val body = s.substringAfter("://")
            val tag = if (body.contains("#")) body.substringAfter("#") else ""
            val main = body.substringBefore("#").substringBefore("?")
            if (main.contains("@")) {
                // ss://base64(method:pass)@host:port
                val user = decode(main.substringBefore("@")) ?: return null
                val hostPort = main.substringAfter("@")
                val host = hostPort.substringBefore(":")
                val port = hostPort.substringAfter(":", "0").toIntOrNull() ?: return null
                return VpnConfig("ss", host, port, user, host, tag.ifEmpty { host })
            }
            // ss://base64(method:pass@host:port)
            val decoded = decode(main) ?: return null
            val user = decoded.substringBefore("@")
            val hostPort = decoded.substringAfter("@")
            val host = hostPort.substringBefore(":")
            val port = hostPort.substringAfter(":", "0").toIntOrNull() ?: return null
            return VpnConfig("ss", host, port, user, host, tag.ifEmpty { host })
        }

        private fun parseVmess(s: String): VpnConfig? {
            val json = decode(s.substringAfter("://")) ?: return null
            val o = JSONObject(json)
            val host = o.optString("add")
            val port = o.optString("port").toIntOrNull() ?: return null
            if (host.isEmpty()) return null
            return VpnConfig("vmess", host, port, o.optString("id"), o.optString("sni", o.optString("host", host)), o.optString("ps", host))
        }

        private fun decode(s: String): String? = try {
            var t = s.replace('-', '+').replace('_', '/')
            while (t.length % 4 != 0) t += "="
            String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}

/** Profiles live in SharedPreferences as a small JSON array. */
class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("obhod", Context.MODE_PRIVATE)

    fun all(): List<VpnConfig> {
        val raw = prefs.getString("configs", "[]") ?: "[]"
        val out = ArrayList<VpnConfig>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(VpnConfig.fromJson(arr.getJSONObject(i)))
        } catch (e: Exception) {
            // corrupted storage -> start clean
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

    var subscriptionUrl: String
        get() = prefs.getString("sub", "") ?: ""
        set(v) = prefs.edit().putString("sub", v).apply()

    /** downloads a subscription (one link per line, base64 body also supported) */
    fun fetchSubscription(url: String): Int {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "Obhod/1.0")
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
