package com.nort8985.obhod

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build

/**
 * VPN shell. It is deliberately conservative: without a tunnel core it refuses to
 * establish a TUN interface, so the phone never loses internet because of this app.
 */
class TunnelService : VpnService() {

    companion object {
        const val ACTION_START = "com.nort8985.obhod.START"
        const val ACTION_STOP = "com.nort8985.obhod.STOP"
        const val CHANNEL = "obhod"
        @Volatile var running = false
            private set
        @Volatile var lastError: String? = null
    }

    private var tun: android.os.ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            else -> startTunnel()
        }
        return START_NOT_STICKY
    }

    private fun startTunnel() {
        lastError = null
        val core = TunnelCore.create(this)
        if (core == null) {
            lastError = "Ядро туннеля не подключено — соединение не устанавливается, " +
                "чтобы не отключить интернет. Подробности в README (TunnelCore)."
            running = false
            stopSelf()
            return
        }
        val config = ConfigStore(this).selected()
        if (config == null) {
            lastError = "Не выбран ни один конфиг."
            running = false
            stopSelf()
            return
        }
        val builder = Builder()
            .setSession("Обход")
            .addAddress("10.111.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .setMtu(1500)
        // keep the app itself outside the tunnel
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: Exception) {
            // ignore
        }
        tun = builder.establish()
        if (tun == null) {
            lastError = "Система не дала создать VPN (отказ в разрешении)."
            running = false
            stopSelf()
            return
        }
        running = true
        startForegroundSafe()
        core.start(tun!!.fileDescriptor, config) { message ->
            lastError = message
            running = false
            stopTunnel()
        }
    }

    private fun startForegroundSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Туннель", NotificationManager.IMPORTANCE_LOW)
                )
            }
            val n: Notification = Notification.Builder(this, CHANNEL)
                .setContentTitle("Обход")
                .setContentText("Туннель запущен")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
            try {
                startForeground(1, n)
            } catch (e: Exception) {
                // Android 14+ requires a foreground service type; the tunnel still works
            }
        }
    }

    private fun stopTunnel() {
        try {
            tun?.close()
        } catch (e: Exception) {
            // ignore
        }
        tun = null
        running = false
        stopForeground(true)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }
}

/**
 * PLACE WHERE A TUNNEL IMPLEMENTATION GOES.
 *
 * A VPN client cannot work without a tunnel core: something has to read IP packets from
 * the TUN descriptor and carry them to the server (Shadowsocks / VLESS / trojan ...).
 * Writing such a core from scratch (a user-space TCP/IP stack plus the proxy protocol)
 * is not something to hand-roll in a weekend, so this project is built to plug an
 * existing one in. `create()` returns null until then, which is why the service refuses
 * to bring the interface up instead of silently cutting your internet.
 *
 * Recommended, all free and open source:
 *   * sing-box  — supports ss / vless / reality / trojan / hysteria, has libbox.aar
 *   * xray-core — vless + reality
 *   * hev-socks5-tunnel — tun2socks on top of a SOCKS5 upstream
 */
interface TunnelCore {
    fun start(fd: Int, config: VpnConfig, onError: (String) -> Unit)

    companion object {
        /** returns null while no core is bundled */
        fun create(service: VpnService): TunnelCore? = null
    }
}
