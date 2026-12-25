package com.touchboost.app

import android.app.Activity
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.IBinder
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku

private const val SERVICE_VERSION = 1
private const val REQUEST_CODE = 100

class MainActivity : Activity() {

    private var svc: ITouchService? = null
    private var nativeReady = false

    private lateinit var tvStatus: TextView
    private lateinit var tvLog: TextView

    private val levels = listOf("LOW" to 130, "MED" to 160, "HIGH" to 230, "EXTREME" to 300)
    private val levelButtons = mutableListOf<Button>()
    private var percent = 130

    private val bgColor = Color.parseColor("#0B1220")
    private val cardColor = Color.parseColor("#172033")
    private val accent = Color.parseColor("#22D3EE")
    private val textColor = Color.parseColor("#E2E8F0")

    private val prefs by lazy { getSharedPreferences("tb", MODE_PRIVATE) }

    private val binderReceived = Shizuku.OnBinderReceivedListener {
        runOnUiThread { connect() }
    }
    private val binderDead = Shizuku.OnBinderDeadListener {
        svc = null
        nativeReady = false
        runOnUiThread { refresh() }
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        runOnUiThread {
            if (result == PackageManager.PERMISSION_GRANTED) bind() else log("Shizuku permission was denied.")
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val s = ITouchService.Stub.asInterface(binder)
            svc = s
            bg {
                val r = s.init(applicationInfo.nativeLibraryDir)
                nativeReady = r.startsWith("ok")
                log("Engine: $r")
                refresh()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            svc = null
            nativeReady = false
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor

        val saved = prefs.getInt("sens", 130)
        percent = if (levels.any { it.second == saved }) saved else 130

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(32), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = "TouchBoost"
            textSize = 24f
            setTextColor(accent)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        })

        tvStatus = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(textColor)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(cardColor)
        }
        root.addView(tvStatus, spaced())

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((name, value) in levels) {
            val b = button("$name\n$value%") { selectLevel(value) }
            b.textSize = 12f
            b.setPadding(0, 0, 0, 0)
            levelButtons.add(b)
            row.addView(b, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        root.addView(row, spaced())
        paintLevels()

        val activate = button("ACTIVATE") { startEngine(0) }
        activate.background = rounded(accent)
        activate.setTextColor(bgColor)
        activate.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        root.addView(activate, spaced(dp(56)))

        val stop = button("STOP") { stopEngine() }
        stop.background = rounded(Color.parseColor("#7F1D1D"))
        stop.setTextColor(Color.WHITE)
        root.addView(stop, spaced(dp(52)))

        tvLog = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            minHeight = dp(180)
            background = rounded(Color.BLACK)
            setTextIsSelectable(true)
        }
        root.addView(tvLog, spaced())

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
            addView(root)
        })

        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)

        log("Pilih level, lalu tekan ACTIVATE.")
        refresh()
    }

    private fun selectLevel(value: Int) {
        percent = value
        prefs.edit().putInt("sens", value).apply()
        paintLevels()
        log("Level: $value%")
        val s = svc ?: return
        if (nativeReady) bg { s.setScale(value * 10) }
    }

    private fun paintLevels() {
        levelButtons.forEachIndexed { i, b ->
            val on = levels[i].second == percent
            b.background = rounded(if (on) accent else cardColor)
            b.setTextColor(if (on) bgColor else textColor)
        }
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun spaced(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { topMargin = dp(14) }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- Shizuku

    private fun connect() {
        try {
            if (!Shizuku.pingBinder()) {
                log("Shizuku is not running. Open the Shizuku app and start it first.")
            } else if (Shizuku.isPreV11()) {
                log("Your Shizuku is too old. Update it from the Play Store or GitHub.")
            } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (Shizuku.shouldShowRequestPermissionRationale()) {
                    log("Permission was denied permanently. Open Shizuku > Authorized apps and allow TouchBoost.")
                } else {
                    Shizuku.requestPermission(REQUEST_CODE)
                }
            } else {
                bind()
            }
        } catch (t: Throwable) {
            log("Shizuku is not ready: ${t.message}")
        }
        refresh()
    }

    private fun bind() {
        if (svc != null) return
        try {
            val args = Shizuku.UserServiceArgs(ComponentName(packageName, TouchService::class.java.name))
                .daemon(true)
                .processNameSuffix("touch")
                .debuggable(false)
                .version(SERVICE_VERSION)
            Shizuku.bindUserService(args, conn)
        } catch (t: Throwable) {
            log("Could not start the service: $t")
        }
    }

    // ----------------------------------------------------------------- actions

    private fun startEngine(autoStop: Int) {
        val s = svc
        if (s == null) {
            log("Menghubungkan ke Shizuku, tekan ACTIVATE lagi setelah siap.")
            connect()
            return
        }
        if (!nativeReady) return log("Engine belum siap, tunggu sebentar.")
        val v = scale1000()
        bg {
            val dev = pickDevice(s.probe(false))
            if (dev == null) {
                log("Layar sentuh tidak ditemukan.")
                return@bg
            }
            val err = s.start(dev, v, autoStop)
            log(
                if (err.isEmpty()) "Running on $dev at ${v / 10}%" + (if (autoStop > 0) " (auto-stops in ${autoStop}s)" else "")
                else "Start failed: $err"
            )
            refresh()
        }
    }

    private fun stopEngine() {
        val s = svc ?: return log("Not connected.")
        bg {
            s.stop()
            log("Stopping...")
            Thread.sleep(1300)
            refresh()
        }
    }

    // ----------------------------------------------------------------- helpers

    /** Returns the path of the first direct-touch multitouch device in a probe() result. */
    private fun pickDevice(probe: String): String? {
        for (line in probe.lines()) {
            val f = line.split("|")
            if (f.size >= 7 && f[2] == "1" && f[3] == "1") return f[0]
        }
        for (line in probe.lines()) {
            val f = line.split("|")
            if (f.size >= 7 && f[2] == "1") return f[0]
        }
        return null
    }

    private fun scale1000(): Int = percent * 10

    private fun refresh() {
        val shizuku = try {
            when {
                !Shizuku.pingBinder() -> "Shizuku: not running"
                Shizuku.isPreV11() -> "Shizuku: too old"
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Shizuku: permission needed"
                else -> "Shizuku: ready"
            }
        } catch (t: Throwable) {
            "Shizuku: not running"
        }
        val service = when {
            svc == null -> "Service: not connected"
            nativeReady -> "Service: ready"
            else -> "Service: engine not loaded"
        }
        val s = svc
        Thread {
            val run = try {
                if (s != null && nativeReady && s.isRunning) "Boost: ON" else "Boost: off"
            } catch (t: Throwable) {
                "Boost: off"
            }
            runOnUiThread { tvStatus.text = "$shizuku\n$service\n$run" }
        }.start()
    }

    private fun log(msg: String) {
        runOnUiThread {
            val old = tvLog.text.toString()
            val joined = if (old.isEmpty()) msg else "$old\n$msg"
            tvLog.text = joined.takeLast(4000)
        }
    }

    private fun bg(f: () -> Unit) {
        Thread {
            try {
                f()
            } catch (t: Throwable) {
                log("Error: $t")
            }
        }.start()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
