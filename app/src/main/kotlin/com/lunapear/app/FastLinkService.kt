package com.lunapear.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Holds a GATT connection to the paired controller so Android keeps the short connection
 * interval we ask for. Android still handles the controller's input itself; this shares the
 * same Bluetooth link and never writes to the controller.
 */
@SuppressLint("MissingPermission") // MainActivity checks BLUETOOTH_CONNECT before starting this.
class FastLinkService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var device: BluetoothDevice? = null
    private var gatt: BluetoothGatt? = null

    private val adapterReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_ON -> connect(autoConnect = true)
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    closeGatt()
                    FastLink.update(FastLink.State.BLUETOOTH_OFF)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerReceiver(adapterReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.getStringExtra(EXTRA_ADDRESS)
        if (intent?.action == ACTION_STOP || address == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        device = adapter.getRemoteDevice(address)
        if (adapter.isEnabled) {
            connect(autoConnect = false)
        } else {
            FastLink.update(FastLink.State.BLUETOOTH_OFF)
        }
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        unregisterReceiver(adapterReceiver)
        gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
        closeGatt()
        FastLink.update(FastLink.State.OFF)
        super.onDestroy()
    }

    private fun connect(autoConnect: Boolean) {
        closeGatt()
        FastLink.update(FastLink.State.CONNECTING)
        gatt = device?.connectGatt(this, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun closeGatt() {
        gatt?.close()
        gatt = null
    }

    private fun requestFastInterval(source: BluetoothGatt) {
        val accepted = source.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        FastLink.update(if (accepted) FastLink.State.ACTIVE else FastLink.State.REFUSED)
    }

    /** Runs [action] on the main thread, unless [source] has been replaced or closed since. */
    private fun onMain(source: BluetoothGatt, action: () -> Unit) {
        main.post { if (source === gatt) action() }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(source: BluetoothGatt, status: Int, newState: Int) {
            onMain(source) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    // Discovery changes the interval itself, so ask for the fast one after it.
                    if (!source.discoverServices()) requestFastInterval(source)
                } else {
                    connect(autoConnect = true)
                }
            }
        }

        override fun onServicesDiscovered(source: BluetoothGatt, status: Int) {
            onMain(source) {
                if (status == BluetoothGatt.GATT_SUCCESS) FastLink.services = describe(source)
                requestFastInterval(source)
            }
        }
    }

    private fun describe(source: BluetoothGatt): List<String> = source.services.flatMap { service ->
        listOf("service ${service.uuid}") + service.characteristics.map {
            "  characteristic ${it.uuid} [${describeProperties(it.properties)}]"
        }
    }

    private fun describeProperties(properties: Int): String = listOf(
        BluetoothGattCharacteristic.PROPERTY_READ to "read",
        BluetoothGattCharacteristic.PROPERTY_WRITE to "write",
        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE to "write-no-response",
        BluetoothGattCharacteristic.PROPERTY_NOTIFY to "notify",
        BluetoothGattCharacteristic.PROPERTY_INDICATE to "indicate",
    ).filter { (flag, _) -> properties and flag != 0 }.joinToString { it.second }

    private fun buildNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, stopIntent(this), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_controller)
            .setContentTitle(getString(R.string.fast_mode))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.turn_off), stop).build())
            .build()
    }

    companion object {
        private const val ACTION_STOP = "com.lunapear.app.STOP"
        private const val EXTRA_ADDRESS = "address"
        private const val CHANNEL_ID = "fast_link"
        private const val NOTIFICATION_ID = 1

        fun startIntent(context: Context, device: BluetoothDevice): Intent =
            Intent(context, FastLinkService::class.java).putExtra(EXTRA_ADDRESS, device.address)

        fun stopIntent(context: Context): Intent =
            Intent(context, FastLinkService::class.java).setAction(ACTION_STOP)
    }
}
