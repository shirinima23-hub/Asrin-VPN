package com.asrin.vpn

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

data class ServerNode(
    val title: String,
    val rawLink: String,
    val host: String,
    val port: Int,
    val pingMs: Long
)

object LinkScraper {

    private val sources = listOf(
        "https://raw.githubusercontent.com/barry-far/V2ray-Configs/main/Sub1.txt",
        "https://raw.githubusercontent.com/yebekhe/TelegramV2rayCollector/main/sub/normal/vless",
        "https://raw.githubusercontent.com/yebekhe/TelegramV2rayCollector/main/sub/normal/vmess",
        "https://raw.githubusercontent.com/soroushmirzaei/telegram-configs-collector/main/protocols/vless"
    )

    suspend fun fetchAndTestServers(): List<ServerNode> = withContext(Dispatchers.IO) {
        val rawLinks = mutableSetOf<String>()

        for (src in sources) {
            try {
                val conn = URL(src).openConnection() as HttpURLConnection
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                var text = conn.inputStream.bufferedReader().readText().trim()
                if (!text.contains("vless://") && !text.contains("vmess://")) {
                    text = String(Base64.decode(text, Base64.DEFAULT))
                }
                text.lines().forEach { line ->
                    val clean = line.trim()
                    if (clean.startsWith("vless://") || clean.startsWith("vmess://")) {
                        rawLinks.add(clean)
                    }
                }
            } catch (_: Exception) { }
        }

        val candidates = rawLinks.shuffled().take(40)
        val tested = candidates.map { link ->
            async {
                val node = parseBasicInfo(link) ?: return@async null
                val ping = tcpPing(node.host, node.port)
                if (ping in 1..2500) node.copy(pingMs = ping) else null
            }
        }.awaitAll().filterNotNull()

        tested.sortedBy { it.pingMs }
    }

    private fun tcpPing(host: String, port: Int): Long {
        return try {
            val start = System.currentTimeMillis()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 2500)
            }
            System.currentTimeMillis() - start
        } catch (_: Exception) {
            -1L
        }
    }

    private fun parseBasicInfo(link: String): ServerNode? {
        return try {
            if (link.startsWith("vless://")) {
                val uri = Uri.parse(link)
                val host = uri.host ?: return null
                val port = if (uri.port != -1) uri.port else 443
                val sec = uri.getQueryParameter("security")?.uppercase() ?: "TCP"
                val name = uri.fragment?.take(18) ?: host
                ServerNode("[VLESS-$sec] $name", link, host, port, 9999)
            } else if (link.startsWith("vmess://")) {
                val b64 = link.removePrefix("vmess://")
                val json = JSONObject(String(Base64.decode(b64, Base64.DEFAULT)))
                val host = json.getString("add")
                val port = json.optInt("port", 443)
                val ps = json.optString("ps", host).take(18)
                ServerNode("[VMESS] $ps", link, host, port, 9999)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    fun buildXrayJson(link: String, socksPort: Int = 10808): String {
        val outbound = if (link.startsWith("vless://")) buildVlessOutbound(link) else buildVmessOutbound(link)
        val root = JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("inbounds", JSONArray().put(JSONObject().apply {
                put("tag", "socks")
                put("port", socksPort)
                put("listen", "127.0.0.1")
                put("protocol", "socks")
                put("settings", JSONObject().put("udp", true))
            }))
            put("outbounds", JSONArray().put(outbound))
        }
        return root.toString(2)
    }

    private fun buildVlessOutbound(link: String): JSONObject {
        val uri = Uri.parse(link)
        val uuid = uri.userInfo ?: ""
        val host = uri.host ?: ""
        val port = if (uri.port != -1) uri.port else 443
        val sec = uri.getQueryParameter("security") ?: "none"
        val net = uri.getQueryParameter("type") ?: "tcp"
        val flow = uri.getQueryParameter("flow") ?: ""

        val userObj = JSONObject().apply {
            put("id", uuid)
            put("encryption", uri.getQueryParameter("encryption") ?: "none")
            if (flow.isNotEmpty()) put("flow", flow)
        }

        val stream = JSONObject().apply {
            put("network", net)
            put("security", sec)
            if (sec == "tls") {
                put("tlsSettings", JSONObject().apply {
                    put("serverName", uri.getQueryParameter("sni") ?: host)
                    put("fingerprint", uri.getQueryParameter("fp") ?: "chrome")
                    put("allowInsecure", true)
                })
            } else if (sec == "reality") {
                put("realitySettings", JSONObject().apply {
                    put("serverName", uri.getQueryParameter("sni") ?: "")
                    put("fingerprint", uri.getQueryParameter("fp") ?: "chrome")
                    put("publicKey", uri.getQueryParameter("pbk") ?: "")
                    put("shortId", uri.getQueryParameter("sid") ?: "")
                    put("spiderX", uri.getQueryParameter("spx") ?: "/")
                })
            }
            if (net == "ws") {
                put("wsSettings", JSONObject().apply {
                    put("path", uri.getQueryParameter("path") ?: "/")
                    put("headers", JSONObject().put("Host", uri.getQueryParameter("host") ?: host))
                })
            }
        }

        return JSONObject().apply {
            put("protocol", "vless")
            put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", host)
                put("port", port)
                put("users", JSONArray().put(userObj))
            })))
            put("streamSettings", stream)
        }
    }

    private fun buildVmessOutbound(link: String): JSONObject {
        val b64 = link.removePrefix("vmess://")
        val data = JSONObject(String(Base64.decode(b64, Base64.DEFAULT)))
        val host = data.getString("add")
        val port = data.optInt("port", 443)
        val net = data.optString("net", "tcp")
        val tls = data.optString("tls", "")

        val stream = JSONObject().apply {
            put("network", net)
            put("security", if (tls == "tls") "tls" else "none")
            if (tls == "tls") {
                put("tlsSettings", JSONObject().apply {
                    put("serverName", data.optString("sni", host))
                    put("allowInsecure", true)
                })
            }
            if (net == "ws") {
                put("wsSettings", JSONObject().apply {
                    put("path", data.optString("path", "/"))
                    put("headers", JSONObject().put("Host", data.optString("host", host)))
                })
            }
        }

        return JSONObject().apply {
            put("protocol", "vmess")
            put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", host)
                put("port", port)
                put("users", JSONArray().put(JSONObject().apply {
                    put("id", data.getString("id"))
                    put("alterId", data.optInt("aid", 0))
                    put("security", "auto")
                }))
            })))
            put("streamSettings", stream)
        }
    }
}
