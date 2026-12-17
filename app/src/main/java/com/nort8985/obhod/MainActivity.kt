package com.nort8985.obhod

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var store: ConfigStore
    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private lateinit var connectBtn: Button
    private lateinit var configView: TextView
    private lateinit var fragmentBtn: Button
    private val REQ_VPN = 1001
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ConfigStore(this)
        setContentView(buildUi())
        refresh()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
            setBackgroundColor(Color.parseColor("#0e1116"))
        }

        root.addView(TextView(this).apply {
            text = "Обход"
            textSize = 26f
            setTextColor(Color.parseColor("#e8eef5"))
            setTypeface(typeface, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Бесплатный клиент под бесплатные конфиги на ядре sing-box: туннель, " +
                "автопереключение профилей, диагностика сети."
            textSize = 13f
            setTextColor(Color.parseColor("#93a1b0"))
            setPadding(0, dp(6), 0, dp(16))
        })

        statusView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#63c6a5"))
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(statusView)

        connectBtn = button("Подключить") { toggleVpn() }
        root.addView(connectBtn)

        root.addView(button("Добавить конфиг (ссылка)") { addConfigDialog() })
        root.addView(button("Загрузить подписку") { subscriptionDialog() })
        root.addView(button("Мои конфиги") { configListDialog() })
        root.addView(button("Проверить серверы") { checkServers() })
        fragmentBtn = button("Фрагментация TLS: ${store.fragmentModeName()}") { fragmentDialog() }
        root.addView(fragmentBtn)
        root.addView(button("Диагностика сети") { runDiagnostics() })

        configView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#c8d3de"))
            setPadding(0, dp(10), 0, dp(10))
        }
        root.addView(configView)

        logView = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#9fb0c0"))
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        root.addView(logView)

        return ScrollView(this).apply { addView(root) }
    }

    private fun button(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 15f
        b.isAllCaps = false
        b.setTextColor(Color.parseColor("#eef3f8"))
        b.setBackgroundColor(Color.parseColor("#1c2430"))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(8)
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    private fun refresh() {
        val c = store.selected()
        val all = store.all()
        fragmentBtn.text = "Фрагментация TLS: ${store.fragmentModeName()}"
        val modeLine = "Фрагментация TLS: ${store.fragmentModeName()}"
        configView.text = if (c == null) {
            "Конфигов пока нет. Добавьте ссылку vless:// / ss:// / trojan:// / vmess:// " +
                "или загрузите подписку.\n$modeLine"
        } else {
            "Выбран: ${c.summary()}\nВсего профилей: ${all.size}\n$modeLine"
        }

        val running = TunnelService.running
        statusView.setTextColor(
            Color.parseColor(if (running) "#63c6a5" else "#e0a458")
        )
        statusView.text = TunnelService.statusLine
        connectBtn.text = if (running) "Отключить" else "Подключить"

        val lines = TunnelService.logLines
        if (lines.isNotEmpty()) {
            logView.text = lines.takeLast(40).joinToString("\n")
        } else {
            TunnelService.lastError?.let { logView.text = it }
        }
    }

    private fun toggleVpn() {
        if (TunnelService.running) {
            startService(Intent(this, TunnelService::class.java).setAction(TunnelService.ACTION_STOP))
            statusView.postDelayed({ refresh() }, 300)
            return
        }
        if (store.selected() == null) {
            toast("Сначала добавьте конфиг")
            return
        }
        val prep = VpnService.prepare(this)
        if (prep != null) {
            startActivityForResult(prep, REQ_VPN)
        } else {
            startTunnelService()
        }
    }

    private fun startTunnelService() {
        val intent = Intent(this, TunnelService::class.java).setAction(TunnelService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        statusView.postDelayed({ refresh() }, 700)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) startTunnelService()
    }

    private fun addConfigDialog() {
        val input = EditText(this).apply {
            hint = "vless://… / ss://… / trojan://… / vmess://…"
            inputType = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(false)
            setTextColor(Color.parseColor("#e8eef5"))
            setHintTextColor(Color.parseColor("#6f7d8c"))
        }
        AlertDialog.Builder(this)
            .setTitle("Ссылка на конфиг")
            .setView(input)
            .setPositiveButton("Добавить") { _, _ ->
                val list = input.text.toString().split('\n', ' ')
                    .mapNotNull { VpnConfig.parse(it) }
                if (list.isEmpty()) {
                    toast("Не понял ссылку")
                } else {
                    list.forEach { store.add(it) }
                    store.selectedIndex = store.all().lastIndex
                    refresh()
                    toast("Добавлено: ${list.size}")
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun subscriptionDialog() {
        val input = EditText(this).apply {
            hint = "https://…/sub"
            setText(store.subscriptionUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Color.parseColor("#e8eef5"))
            setHintTextColor(Color.parseColor("#6f7d8c"))
        }
        AlertDialog.Builder(this)
            .setTitle("Подписка")
            .setView(input)
            .setPositiveButton("Загрузить") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isEmpty()) return@setPositiveButton
                store.subscriptionUrl = url
                logView.text = "Загружаю подписку…"
                Thread {
                    val msg = try {
                        val n = store.fetchSubscription(url)
                        "Загружено профилей: $n"
                    } catch (e: Exception) {
                        "Ошибка: ${e.message}"
                    }
                    runOnUiThread {
                        logView.text = msg
                        refresh()
                    }
                }.start()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun configListDialog() {
        val list = store.all()
        if (list.isEmpty()) {
            toast("Пусто")
            return
        }
        val labels = list.mapIndexed { i, c -> "${i + 1}. ${c.summary()}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Профили")
            .setItems(labels) { _, which ->
                store.selectedIndex = which
                refresh()
                toast("Выбран: ${list[which].summary()}")
            }
            .setNeutralButton("Удалить последний") { _, _ ->
                store.remove(list.lastIndex)
                refresh()
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    /** параллельная проверка всех серверов: TCP-коннект с замером задержки */
    private fun checkServers() {
        val list = store.all()
        if (list.isEmpty()) {
            toast("Список пуст")
            return
        }
        statusView.text = "Проверяю ${list.size} серверов…"
        logView.text = "Параллельная проверка серверов (таймаут 2.5 с)…"
        Thread {
            val results = ServerCheck.checkAll(list)
            runOnUiThread {
                val alive = results.count { it.ok }
                statusView.text = "Серверы: $alive из ${results.size} отвечают"
                logView.text = results.joinToString("\n") { it.line() } +
                    "\n\nНажмите на строку в списке, чтобы выбрать профиль."
                showServerResults(results)
            }
        }.start()
    }

    private fun showServerResults(results: List<ServerCheck.Result>) {
        val labels = results.map { it.line() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Проверка серверов")
            .setItems(labels) { _, which ->
                val chosen = results[which].config
                val index = store.all().indexOfFirst { it.uri() == chosen.uri() }
                if (index >= 0) store.selectedIndex = index
                refresh()
                toast(
                    if (results[which].ok) "Выбран: ${chosen.summary()}"
                    else "Не отвечает: ${chosen.host}:${chosen.port}"
                )
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    /**
     * Два способа дробления TLS-рукопожатия (помогает против DPI по SNI):
     * record_fragment — режем на несколько TLS-записей (лёгкий режим),
     * fragment — плюс разбиение на TCP-сегменты (сильный, медленнее).
     */
    private fun fragmentDialog() {
        val modes = arrayOf(
            "Выключена",
            "Лёгкая — record_fragment (рекомендуется)",
            "Сильная — fragment + record_fragment (медленнее)"
        )
        AlertDialog.Builder(this)
            .setTitle("Фрагментация TLS")
            .setSingleChoiceItems(modes, store.fragmentMode) { dialog, which ->
                dialog.dismiss()
                store.fragmentMode = which
                refresh()
                toast("Фрагментация TLS: ${store.fragmentModeName()}")
                if (TunnelService.running) {
                    startService(
                        Intent(this, TunnelService::class.java).setAction(TunnelService.ACTION_STOP)
                    )
                    statusView.postDelayed({ startTunnelService() }, 1200)
                }
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    private fun runDiagnostics() {
        logView.text = "Проверяю сеть…"
        Thread {
            val res = Diagnostics.run { line ->
                runOnUiThread { logView.append(line + "\n") }
            }
            runOnUiThread {
                logView.text = res.text
                statusView.text = "Проверка завершена"
            }
        }.start()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
