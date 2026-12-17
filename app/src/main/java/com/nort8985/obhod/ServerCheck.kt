package com.nort8985.obhod

import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Быстрая проверка серверов: параллельный TCP-коннект к host:port с замером задержки.
 * Туннель не поднимает — просто за пару секунд показывает, какие серверы вообще отвечают.
 */
object ServerCheck {

    class Result(
        val config: VpnConfig,
        val ok: Boolean,
        val delayMs: Long,
        val error: String
    ) {
        fun line(): String = if (ok) {
            "✓ ${delayMs} мс · ${config.summary()}"
        } else {
            "✗ нет ответа · ${config.summary()}"
        }
    }

    /** проверяет все профили одновременно; таймаут на один сервер — [timeoutMs] */
    fun checkAll(configs: List<VpnConfig>, timeoutMs: Int = 2500): List<Result> {
        if (configs.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(8, configs.size))
        return try {
            val tasks = configs.map { config -> Callable { check(config, timeoutMs) } }
            val futures = pool.invokeAll(tasks, (timeoutMs + 3000).toLong(), TimeUnit.MILLISECONDS)
            futures.mapIndexed { index, future ->
                if (future.isCancelled) {
                    Result(configs[index], false, 0, "таймаут")
                } else {
                    try {
                        future.get()
                    } catch (e: Exception) {
                        Result(configs[index], false, 0, e.message ?: "ошибка")
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun check(config: VpnConfig, timeoutMs: Int): Result {
        val started = System.currentTimeMillis()
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(config.host, config.port), timeoutMs)
            }
            Result(config, true, System.currentTimeMillis() - started, "")
        } catch (e: Exception) {
            Result(config, false, 0, e.message ?: e.javaClass.simpleName)
        }
    }
}
