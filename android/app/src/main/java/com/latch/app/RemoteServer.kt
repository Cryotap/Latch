package com.latch.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * Tiny LAN web server. All request handling is in the Rust core (Native.remoteHandle);
 * this class only owns the socket and applies the lock-mode change Rust asks for.
 */
object RemoteServer {
    const val PORT = 8765
    const val SERVICE_TYPE = "_latch._tcp."
    private const val MAX_REQUEST = 8192

    @Volatile var onChange: (() -> Unit)? = null
    private var server: ServerSocket? = null
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var starting = false
    private var regListener: NsdManager.RegistrationListener? = null
    private var appCtx: Context? = null

    /** Announces this phone on the Wi-Fi so another Latch can find it without typing an address. */
    private fun announce(ctx: Context) {
        try {
            val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo()
            info.serviceName = "Latch " + (Build.MODEL ?: "phone")
            info.serviceType = SERVICE_TYPE
            info.port = PORT
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
            synchronized(this) { regListener = l }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) { }
    }

    private fun unannounce() {
        val ctx = appCtx ?: return
        var l: NsdManager.RegistrationListener? = null
        synchronized(this) {
            l = regListener
            regListener = null
        }
        val reg = l
        try {
            if (reg != null) (ctx.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(reg)
        } catch (e: Exception) { }
    }

    @Synchronized
    fun start(ctx: Context) {
        if (server != null || starting) return
        starting = true
        val app = ctx.applicationContext
        appCtx = app
        // Bind off the main thread.
        Thread {
            try {
                val ss = ServerSocket(PORT)
                synchronized(this) { server = ss }
                announce(app)
                while (!ss.isClosed) {
                    try {
                        val s = ss.accept()
                        Thread { serve(app, s) }.start()
                    } catch (e: Exception) {
                        break
                    }
                }
            } catch (e: Exception) {
            } finally {
                unannounce()
                synchronized(this) { server = null }
                starting = false
            }
        }.start()
    }

    @Synchronized
    fun stop() {
        unannounce()
        try {
            server?.close()
        } catch (e: Exception) { }
        server = null
    }

    /** http://<wifi address>:8765, or null when the phone has no local network address. */
    fun address(): String? {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) {
                    val h = a.hostAddress ?: continue
                    if (a.isSiteLocalAddress && !h.contains(':')) return "http://$h:$PORT"
                }
            }
        } catch (e: Exception) { }
        return null
    }

    private fun readRequest(s: Socket): String {
        val inp = s.getInputStream()
        val buf = ByteArrayOutputStream()
        val chunk = ByteArray(2048)
        var headEnd = -1
        var need = Int.MAX_VALUE
        while (buf.size() < need && buf.size() < MAX_REQUEST) {
            val n = inp.read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            if (headEnd < 0) {
                val t = buf.toString("ISO-8859-1")
                val i = t.indexOf("\r\n\r\n")
                if (i >= 0) {
                    headEnd = i + 4
                    val m = Regex("(?i)content-length:\\s*(\\d+)").find(t.substring(0, i))
                    val len = m?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    need = headEnd + len.coerceAtMost(MAX_REQUEST)
                }
            }
        }
        return buf.toString("UTF-8")
    }

    private fun serve(ctx: Context, s: Socket) {
        try {
            s.soTimeout = 5000
            val raw = readRequest(s)
            val ip = s.inetAddress?.hostAddress ?: ""
            val out = Native.remoteHandle(raw, ip, System.currentTimeMillis())
            s.getOutputStream().apply {
                write(out.toByteArray(Charsets.UTF_8))
                flush()
            }
            apply(ctx)
        } catch (e: Exception) {
        } finally {
            try {
                s.close()
            } catch (e: Exception) { }
        }
    }

    private fun apply(ctx: Context) {
        val act = Native.remoteTakeAction()
        if (act < 0) return
        val p = Prefs(ctx)
        p.lockOn = act == 1
        if (act == 0) Native.resetSession()
        Guardian.sync(ctx)
        p.remoteData = Native.remoteDump()
        ui.post { onChange?.invoke() }
    }
}
