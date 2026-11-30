package com.latch.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Talks to another phone's Latch over the local network. Call from a background thread. */
object RemoteClient {
    private class Reply(val code: Int, val json: JSONObject?, val error: String?)

    fun normalize(addr: String): String {
        var a = addr.trim().trimEnd('/')
        if (!a.startsWith("http://")) a = "http://$a"
        val host = a.removePrefix("http://")
        if (!host.contains(':')) a = "$a:${RemoteServer.PORT}"
        return a
    }

    private fun call(addr: String, method: String, path: String, token: String?, form: String?): Reply {
        return try {
            val c = URL(normalize(addr) + path).openConnection() as HttpURLConnection
            c.connectTimeout = 3000
            c.readTimeout = 5000
            c.requestMethod = method
            if (token != null) c.setRequestProperty("X-Token", token)
            if (form != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            c.disconnect()
            val j = try { JSONObject(text) } catch (e: Exception) { null }
            Reply(code, j, null)
        } catch (e: Exception) {
            Reply(0, null, "Can't reach that phone. Same Wi-Fi? Is Remote control on?")
        }
    }

    private fun failure(r: Reply): String? {
        if (r.error != null) return r.error
        if (r.code == 503) return "Remote control is off on that phone."
        if (r.code in 200..299) return null
        return r.json?.optString("error")?.takeIf { it.isNotEmpty() } ?: "Something went wrong (${r.code})."
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Returns (request id, error). */
    fun requestAccess(addr: String, name: String): Pair<String?, String?> {
        val r = call(addr, "POST", "/api/request", null, "name=${enc(name)}")
        val e = failure(r)
        return if (e != null) Pair(null, e) else Pair(r.json?.optString("id"), null)
    }

    /** Returns (status, token, error). status: pending, allowed, denied, unknown. */
    fun poll(addr: String, id: String): Triple<String, String?, String?> {
        val r = call(addr, "GET", "/api/poll?id=${enc(id)}", null, null)
        val e = failure(r)
        if (e != null) return Triple("error", null, e)
        val j = r.json
        return Triple(j?.optString("status") ?: "unknown", j?.optString("token"), null)
    }

    /** "on", "off", "revoked" or "offline". */
    fun status(addr: String, token: String): String {
        val r = call(addr, "GET", "/api/status", token, null)
        if (r.code == 401) return "revoked"
        if (failure(r) != null) return "offline"
        return if (r.json?.optBoolean("lock") == true) "on" else "off"
    }

    /** null when it worked, otherwise a message. */
    fun setLock(addr: String, token: String, on: Boolean, password: String): String? {
        val r = call(addr, "POST", "/api/lock", token, "on=${if (on) 1 else 0}&password=${enc(password)}")
        return failure(r)
    }
}
