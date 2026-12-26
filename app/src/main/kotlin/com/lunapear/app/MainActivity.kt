package com.lunapear.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val normalTiming = ReportTiming()
    private val fastTiming = ReportTiming()

    /** Reports before this time are ignored, while a new interval takes effect. */
    private var settledAtNanos = 0L
    private var lastState = FastLink.State.OFF
    private var inputOverBluetooth: Boolean? = null

    private lateinit var inputStatus: TextView
    private lateinit var fastSwitch: Switch
    private lateinit var fastState: TextView
    private lateinit var normalText: TextView
    private lateinit var fastText: TextView

    private val refresh = object : Runnable {
        override fun run() {
            showTiming()
            main.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        inputStatus = findViewById(R.id.input_status)
        fastSwitch = findViewById(R.id.fast_switch)
        fastState = findViewById(R.id.fast_state)
        normalText = findViewById(R.id.timing_normal)
        fastText = findViewById(R.id.timing_fast)

        fastSwitch.setOnClickListener {
            if (fastSwitch.isChecked) turnOnFastMode() else stopService(FastLinkService.stopIntent(this))
        }
        findViewById<Button>(R.id.reset).setOnClickListener {
            normalTiming.reset()
            fastTiming.reset()
            showTiming()
        }
        findViewById<Button>(R.id.share).setOnClickListener { shareReport() }

        if (Build.VERSION.SDK_INT >= 30) {
            // Deliver every report as it arrives instead of batching them once per frame.
            window.decorView.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_JOYSTICK)
        }
    }

    override fun onStart() {
        super.onStart()
        lastState = FastLink.state
        FastLink.listener = ::showState
        showState()
        main.post(refresh)
    }

    override fun onStop() {
        main.removeCallbacks(refresh)
        FastLink.listener = null
        normalTiming.interrupt()
        fastTiming.interrupt()
        super.onStop()
    }

    // Controller input is measured here rather than used to move around the screen.

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!noteLunaInput(event)) return super.dispatchGenericMotionEvent(event)
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            for (i in 0 until event.historySize) recordReport(historicalNanos(event, i))
            recordReport(eventNanos(event))
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val gamepadKey = event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
            event.isFromSource(InputDevice.SOURCE_JOYSTICK)
        if (gamepadKey && noteLunaInput(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Returns whether [event] came from a Luna controller, and shows how it is connected. */
    private fun noteLunaInput(event: InputEvent): Boolean {
        val device = event.device ?: return false
        if (!LunaIds.isLuna(device.vendorId, device.productId)) return false
        val bluetooth = LunaIds.isBluetooth(device.vendorId, device.productId)
        if (bluetooth != inputOverBluetooth) {
            inputOverBluetooth = bluetooth
            val link = getString(if (bluetooth) R.string.bluetooth else R.string.usb)
            inputStatus.text = getString(R.string.input_found, link)
        }
        return true
    }

    private fun recordReport(timestampNanos: Long) {
        // USB reports say nothing about the Bluetooth interval being compared.
        if (inputOverBluetooth != true || timestampNanos < settledAtNanos) return
        when (FastLink.state) {
            FastLink.State.ACTIVE -> fastTiming.add(timestampNanos)
            FastLink.State.OFF -> normalTiming.add(timestampNanos)
            else -> Unit
        }
    }

    private fun eventNanos(event: MotionEvent): Long =
        if (Build.VERSION.SDK_INT >= 34) event.eventTimeNanos else event.eventTime * NANOS_PER_MS

    private fun historicalNanos(event: MotionEvent, index: Int): Long =
        if (Build.VERSION.SDK_INT >= 34) {
            event.getHistoricalEventTimeNanos(index)
        } else {
            event.getHistoricalEventTime(index) * NANOS_PER_MS
        }

    private fun turnOnFastMode() {
        val missing = missingPermissions()
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
        } else {
            chooseController()
        }
    }

    private fun missingPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        // Notifications are optional: without them the mode works but shows no notification.
        if (Manifest.permission.BLUETOOTH_CONNECT in missingPermissions()) {
            cancelTurnOn(R.string.permission_needed)
        } else {
            chooseController()
        }
    }

    @SuppressLint("MissingPermission") // Only reached once BLUETOOTH_CONNECT is granted.
    private fun chooseController() {
        val paired = getSystemService(BluetoothManager::class.java).adapter
            ?.bondedDevices.orEmpty().toList()
        val named = paired.filter { it.name.orEmpty().contains("luna", ignoreCase = true) }
        val choices = named.ifEmpty { paired }
        when {
            choices.isEmpty() -> cancelTurnOn(R.string.no_devices)
            named.size == 1 -> startFastMode(named.single())
            else -> AlertDialog.Builder(this)
                .setTitle(R.string.choose_device)
                .setItems(
                    choices.map { it.name ?: getString(R.string.unnamed_device) }.toTypedArray(),
                ) { _, index -> startFastMode(choices[index]) }
                .setOnCancelListener { showState() }
                .show()
        }
    }

    private fun startFastMode(device: BluetoothDevice) {
        startForegroundService(FastLinkService.startIntent(this, device))
    }

    private fun cancelTurnOn(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        showState()
    }

    private fun showState() {
        val state = FastLink.state
        if (state != lastState) {
            lastState = state
            settledAtNanos = SystemClock.uptimeMillis() * NANOS_PER_MS + SETTLE_NANOS
            normalTiming.interrupt()
            fastTiming.interrupt()
        }
        fastSwitch.isChecked = state != FastLink.State.OFF
        fastState.setText(
            when (state) {
                FastLink.State.OFF -> R.string.state_off
                FastLink.State.CONNECTING -> R.string.state_connecting
                FastLink.State.ACTIVE -> R.string.state_active
                FastLink.State.REFUSED -> R.string.state_refused
                FastLink.State.BLUETOOTH_OFF -> R.string.state_bluetooth_off
            },
        )
    }

    private fun showTiming() {
        normalText.text = describe(R.string.timing_normal, normalTiming)
        fastText.text = describe(R.string.timing_fast, fastTiming)
    }

    private fun describe(label: Int, timing: ReportTiming): String {
        val summary = timing.summary() ?: return getString(R.string.timing_empty, getString(label))
        return getString(
            R.string.timing_row,
            getString(label),
            summary.reportsPerSecond,
            summary.medianMs,
            summary.p95Ms,
            summary.gaps,
        )
    }

    private fun shareReport() {
        val report = buildString {
            appendLine("LunaPear report")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            appendLine()
            appendLine(describe(R.string.timing_normal, normalTiming))
            appendLine(describe(R.string.timing_fast, fastTiming))
            appendLine()
            appendLine("Bluetooth services:")
            FastLink.services.ifEmpty { listOf("not read yet") }.forEach { appendLine(it) }
        }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private companion object {
        const val REQUEST_PERMISSIONS = 1
        const val NANOS_PER_MS = 1_000_000L
        const val SETTLE_NANOS = 2_000_000_000L
    }
}
