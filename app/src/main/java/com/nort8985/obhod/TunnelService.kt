package com.nort8985.obhod

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Base64
import android.util.Log
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import io.nekohasekai.libbox.NetworkInterface as BoxInterface
import io.nekohasekai.libbox.Notification as BoxNotification

/**
 * VPN-сервис на sing-box (libbox.aar собирается в GitHub Actions из исходников).
 *
 * Что делает сервис:
 *  1. поднимает ядро sing-box внутри процесса приложения;
 *  2. отдаёт ядру TUN-дескриптор, созданный через VpnService.Builder;
 *  3. защищает исходящие сокеты ядра (protect), чтобы они не уходили в собственный туннель;
 *  4. проверяет связь через туннель и само переключается на следующий профиль из списка,
 *     если текущий сервер перестал отвечать (мобильный интернет любит менять правила).
 *
 * Честное ограничение: если оператор пускает только адреса из белого списка, публичный
 * сервер из подписки туда не входит — туннель поднимется, но трафик до сервера не пойдёт.
 */
class TunnelService : VpnService(), PlatformInterface, CommandServerHandler {

    companion object {
        const val ACTION_START = "com.nort8985.obhod.START"
        const val ACTION_STOP = "com.nort8985.obhod.STOP"

        private const val CHANNEL = "obhod"
        private const val TAG = "Obhod"
        // cleartext HTTP на targetSdk 28+ запрещён, поэтому проверяем по HTTPS
        private val PROBE_URLS = arrayOf(
            "https://cp.cloudflare.com/generate_204",
            "https://www.gstatic.com/generate_204"
        )
        private const val HEALTH_INTERVAL = 25_000L
        private const val PROBE_TIMEOUT = 2500

        @Volatile var running = false
        @Volatile var statusLine = "Не подключено"
        @Volatile var lastError: String? = null
        val logLines = CopyOnWriteArrayList<String>()

        fun log(line: String) {
            Log.i(TAG, line)
            logLines.add(line)
            while (logLines.size > 200) logLines.removeAt(0)
        }
    }

    private var tunFd: ParcelFileDescriptor? = null
    private var commandServer: CommandServer? = null
    private var worker: Thread? = null
    private var interfaceListener: InterfaceUpdateListener? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile private var stopRequested = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRequested = true
            if (worker == null) shutdown()
            return START_NOT_STICKY
        }
        startForegroundSafe()
        if (worker != null) return START_STICKY
        stopRequested = false
        lastError = null
        running = false
        statusLine = "Подключаюсь…"
        worker = Thread({ lifecycle() }, "obhod-tunnel").also { it.start() }
        return START_STICKY
    }

    // ------------------------------------------------------------------ жизненный цикл

    private fun lifecycle() {
        val store = ConfigStore(this)
        val configs = store.all()
        if (configs.isEmpty()) {
            finishWith("Нет профилей: добавьте ссылку или загрузите подписку.")
            return
        }
        try {
            BoxInit.ensure(this)
        } catch (e: Throwable) {
            finishWith("Не удалось инициализировать ядро: ${e.message}")
            return
        }

        val server: CommandServer
        try {
            val created = CommandServer(this, this)
            created.start()
            server = created
            commandServer = created
            log("ядро sing-box ${Libbox.version()} запущено")
        } catch (e: Throwable) {
            finishWith("Не удалось запустить ядро: ${e.message}")
            return
        }

        var startIndex = store.selectedIndex.coerceIn(0, configs.lastIndex)
        while (!stopRequested) {
            val connected = tryAll(server, configs, startIndex)
            if (connected == null) {
                running = false
                statusLine = "Нет рабочего сервера. Повтор через 30 с."
                log("ни один профиль не дал интернета")
                if (!sleepInterruptible(30_000)) break
                continue
            }
            running = true
            statusLine = "Подключено: ${connected.summary()}"
            log("туннель работает: ${connected.summary()}")

            var bad = 0
            while (!stopRequested && bad < 2) {
                if (!sleepInterruptible(HEALTH_INTERVAL)) break
                refreshDefaultInterface()
                if (probe()) {
                    bad = 0
                } else {
                    bad++
                    log("проверка связи не прошла ($bad/2)")
                }
            }
            if (stopRequested) break
            running = false
            statusLine = "Связь пропала — меняю сервер"
            log("связь пропала, переключаюсь на другой профиль")
            startIndex = (startIndex + 1) % configs.size
            runCatching { server.closeService() }
        }
        shutdown()
    }

    private fun tryAll(server: CommandServer, configs: List<VpnConfig>, startIndex: Int): VpnConfig? {
        for (offset in configs.indices) {
            if (stopRequested) return null
            val index = (startIndex + offset) % configs.size
            val config = configs[index]
            statusLine = "Пробую ${config.summary()}"
            log("профиль: ${config.summary()}")

            val json = try {
                SingBoxConfig.build(config, ConfigStore(this).fragmentMode)
            } catch (e: Exception) {
                log("профиль пропущен: ${e.message}")
                continue
            }

            try {
                val options = OverrideOptions()
                options.autoRedirect = false
                server.startOrReloadService(json, options)
            } catch (e: Throwable) {
                log("ядро не приняло конфиг: ${e.message}")
                runCatching { server.closeService() }
                continue
            }

            if (probe()) {
                ConfigStore(this).selectedIndex = index
                return config
            }
            log("через ${config.summary()} интернета нет")
            runCatching { server.closeService() }
        }
        return null
    }

    /**
     * Настоящая проверка: запрос идёт через туннель, поэтому виден реальный результат.
     * Два адреса опрашиваются одновременно с таймаутом 2.5 с — проверка заметно быстрее.
     */
    private fun probe(): Boolean {
        if (!sleepInterruptible(600)) return false
        if (stopRequested) return false
        val success = AtomicBoolean(false)
        val finished = CountDownLatch(PROBE_URLS.size)
        val workers = PROBE_URLS.map { url ->
            Thread({
                try {
                    if (!success.get()) {
                        var connection: HttpURLConnection? = null
                        try {
                            connection = URL(url).openConnection() as HttpURLConnection
                            connection.connectTimeout = PROBE_TIMEOUT
                            connection.readTimeout = PROBE_TIMEOUT
                            connection.instanceFollowRedirects = false
                            connection.setRequestProperty("User-Agent", "Obhod/1.3")
                            val code = connection.responseCode
                            if (code in 200..399) success.set(true)
                        } catch (e: Exception) {
                            Log.d(TAG, "probe $url: ${e.message}")
                        } finally {
                            try {
                                connection?.disconnect()
                            } catch (e: Exception) {
                                // ignore
                            }
                        }
                    }
                } finally {
                    finished.countDown()
                }
            }, "obhod-probe").also {
                it.isDaemon = true
                it.start()
            }
        }
        try {
            finished.await((PROBE_TIMEOUT + 700).toLong(), TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            // выходим по остановке
        }
        workers.forEach { it.interrupt() }
        return success.get()
    }

    private fun sleepInterruptible(millis: Long): Boolean {
        var left = millis
        while (left > 0) {
            if (stopRequested) return false
            val step = if (left < 500) left else 500
            try {
                Thread.sleep(step)
            } catch (e: InterruptedException) {
                return false
            }
            left -= step
        }
        return !stopRequested
    }

    private fun finishWith(message: String) {
        lastError = message
        statusLine = message
        log(message)
        shutdown()
    }

    private fun shutdown() {
        running = false
        if (lastError == null) statusLine = "Не подключено"
        unregisterNetworkCallback()
        interfaceListener = null
        try {
            commandServer?.closeService()
        } catch (e: Exception) {
            // ignore
        }
        try {
            commandServer?.close()
        } catch (e: Exception) {
            // ignore
        }
        commandServer = null
        try {
            tunFd?.close()
        } catch (e: Exception) {
            // ignore
        }
        tunFd = null
        worker = null
        try {
            stopForeground(true)
        } catch (e: Exception) {
            // ignore
        }
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun startForegroundSafe() {
        val builder: Notification.Builder
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Туннель", NotificationManager.IMPORTANCE_LOW)
                )
            }
            builder = Notification.Builder(this, CHANNEL)
        } else {
            builder = Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("Обход")
            .setContentText("Туннель работает")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
        try {
            startForeground(1, notification)
        } catch (e: Exception) {
            log("foreground: ${e.message}")
        }
    }

    override fun onRevoke() {
        stopRequested = true
        super.onRevoke()
    }

    override fun onDestroy() {
        stopRequested = true
        unregisterNetworkCallback()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ CommandServerHandler

    override fun serviceStop() {
        stopRequested = true
    }

    override fun serviceReload() {
        // ядро само перечитает конфиг при переподключении
    }

    override fun getSystemProxyStatus(): SystemProxyStatus? {
        val status = SystemProxyStatus()
        status.available = false
        status.enabled = false
        return status
    }

    override fun setSystemProxyEnabled(isEnabled: Boolean) {
        // системный прокси не используем
    }

    override fun writeDebugMessage(message: String?) {
        if (!message.isNullOrBlank()) log(message)
    }

    // ------------------------------------------------------------------ PlatformInterface

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        try {
            protect(fd)
        } catch (e: Exception) {
            log("protect($fd): ${e.message}")
        }
    }

    override fun useProcFS(): Boolean = false

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun clearDNSCache() {
        // кеш DNS живёт внутри ядра
    }

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun readWIFIState(): WIFIState? = null

    override fun sendNotification(notification: BoxNotification) {
        // уведомления ядра не нужны
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        throw UnsupportedOperationException("определение владельца соединения не поддерживается")
    }

    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) throw IllegalStateException("нет разрешения на VPN")

        val builder = Builder()
            .setSession("Обход")
            .setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        val inet4 = options.inet4Address
        while (inet4.hasNext()) {
            val prefix = inet4.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }
        val inet6 = options.inet6Address
        while (inet6.hasNext()) {
            val prefix = inet6.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }

        if (options.autoRoute) {
            try {
                val dns = options.dnsServerAddress
                if (dns != null && dns.value.isNotEmpty()) builder.addDnsServer(dns.value)
            } catch (e: Exception) {
                log("DNS туннеля: ${e.message}")
            }
            addRoutes(builder, options.inet4RouteRange, "0.0.0.0", 0)
            addRoutes(builder, options.inet6RouteRange, "::", 0)
        }

        // старый дескриптор закрываем до нового establish(), иначе Android ругается
        val old = tunFd
        tunFd = null
        if (old != null) {
            runCatching { old.close() }
        }

        val descriptor = builder.establish()
            ?: throw IllegalStateException("система не дала создать VPN (нет разрешения или отозвано)")
        tunFd = descriptor
        lastError = null
        return descriptor.fd
    }

    private fun addRoutes(
        builder: Builder,
        ranges: RoutePrefixIterator,
        fallbackAddress: String,
        fallbackPrefix: Int
    ) {
        var added = false
        while (ranges.hasNext()) {
            val prefix = ranges.next()
            try {
                builder.addRoute(prefix.address(), prefix.prefix())
                added = true
            } catch (e: Exception) {
                log("маршрут ${prefix.address()}/${prefix.prefix()}: ${e.message}")
            }
        }
        if (!added) {
            runCatching { builder.addRoute(fallbackAddress, fallbackPrefix) }
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        interfaceListener = listener
        registerNetworkCallback()
        refreshDefaultInterface()
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        if (interfaceListener === listener) interfaceListener = null
        unregisterNetworkCallback()
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val result = ArrayList<BoxInterface>()
        try {
            val manager = getSystemService(ConnectivityManager::class.java)
            if (manager != null) {
                for (network in manager.allNetworks) {
                    val caps = manager.getNetworkCapabilities(network) ?: continue
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                    val link = manager.getLinkProperties(network) ?: continue
                    val name = link.interfaceName ?: continue
                    if (name.isEmpty()) continue
                    val device = try {
                        NetworkInterface.getByName(name)
                    } catch (e: Exception) {
                        null
                    } ?: continue

                    val boxInterface = BoxInterface()
                    boxInterface.name = name
                    boxInterface.index = device.index
                    runCatching { boxInterface.mtu = device.mtu }

                    var flags = 0
                    try {
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                            flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
                        }
                        if (device.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
                        if (device.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
                        if (device.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
                    } catch (e: Exception) {
                        // ignore
                    }
                    boxInterface.flags = flags
                    boxInterface.metered =
                        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    boxInterface.type = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                        else -> Libbox.InterfaceTypeOther
                    }
                    boxInterface.dnsServer = StringArray(
                        link.dnsServers.mapNotNull { it.hostAddress }.iterator()
                    )
                    boxInterface.addresses = StringArray(
                        device.interfaceAddresses.mapNotNull { address ->
                            val host = address.address?.hostAddress ?: return@mapNotNull null
                            if (host.contains(':')) {
                                val clean = host.substringBefore('%')
                                "$clean/${address.networkPrefixLength}"
                            } else {
                                "$host/${address.networkPrefixLength}"
                            }
                        }.iterator()
                    )
                    result.add(boxInterface)
                }
            }
        } catch (e: Exception) {
            log("список интерфейсов: ${e.message}")
        }
        return InterfaceArray(result.iterator())
    }

    override fun systemCertificates(): StringIterator {
        val certificates = ArrayList<String>()
        try {
            val store = KeyStore.getInstance("AndroidCAStore")
            store.load(null, null)
            val aliases = store.aliases()
            while (aliases.hasMoreElements()) {
                val certificate = store.getCertificate(aliases.nextElement()) as? X509Certificate ?: continue
                val body = Base64.encodeToString(certificate.encoded, Base64.NO_WRAP)
                certificates.add("-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----")
            }
        } catch (e: Exception) {
            log("сертификаты системы: ${e.message}")
        }
        return StringArray(certificates.iterator())
    }

    // ------------------------------------------------------------------ сеть

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refreshDefaultInterface()
            }

            override fun onLost(network: Network) {
                refreshDefaultInterface()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                refreshDefaultInterface()
            }
        }
        try {
            manager.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            log("монитор сети: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
        } catch (e: Exception) {
            // ignore
        }
    }

    /**
     * Сообщает ядру, через какой интерфейс выходить в интернет.
     * VPN-сеть самого приложения игнорируется — иначе получится петля.
     */
    private fun refreshDefaultInterface() {
        val listener = interfaceListener ?: return
        try {
            val manager = getSystemService(ConnectivityManager::class.java) ?: return
            val network = underlyingNetwork(manager)
            if (network == null) {
                listener.updateDefaultInterface("", -1, false, false)
                return
            }
            val link = manager.getLinkProperties(network)
            val name = link?.interfaceName ?: ""
            if (name.isEmpty()) {
                listener.updateDefaultInterface("", -1, false, false)
                return
            }
            val index = try {
                NetworkInterface.getByName(name)?.index ?: -1
            } catch (e: Exception) {
                -1
            }
            val caps = manager.getNetworkCapabilities(network)
            val metered = caps != null &&
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            listener.updateDefaultInterface(name, index, metered, false)
            Log.d(TAG, "default interface: $name ($index)")
        } catch (e: Exception) {
            log("интерфейс по умолчанию: ${e.message}")
        }
    }

    private fun underlyingNetwork(manager: ConnectivityManager): Network? {
        val active = manager.activeNetwork
        if (active != null) {
            val caps = manager.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return active
        }
        var best: Network? = null
        var bestValidated = false
        for (network in manager.allNetworks) {
            val caps = manager.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (best == null || (validated && !bestValidated)) {
                best = network
                bestValidated = validated
            }
        }
        return best
    }

    // ------------------------------------------------------------------ обёртки над итераторами

    private class InterfaceArray(
        private val iterator: Iterator<BoxInterface>
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = iterator.hasNext()

        override fun next(): BoxInterface = iterator.next()
    }

    private class StringArray(
        private val iterator: Iterator<String>
    ) : StringIterator {
        override fun len(): Int = 0

        override fun hasNext(): Boolean = iterator.hasNext()

        override fun next(): String = iterator.next()
    }
}

/** Инициализация ядра sing-box: один раз на процесс. */
object BoxInit {
    @Volatile private var done = false

    @Synchronized
    fun ensure(context: Context) {
        if (done) return
        val base = context.filesDir
        val working = context.getExternalFilesDir(null) ?: base
        val temp = context.cacheDir
        base.mkdirs()
        working.mkdirs()
        temp.mkdirs()
        val options = SetupOptions()
        options.basePath = base.path
        options.workingPath = working.path
        options.tempPath = temp.path
        options.fixAndroidStack = false
        options.logMaxLines = 200
        options.debug = false
        Libbox.setup(options)
        runCatching { Libbox.setLocale("ru_RU") }
        done = true
    }
}
