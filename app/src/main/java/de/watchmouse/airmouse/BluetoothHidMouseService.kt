package de.watchmouse.airmouse

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

data class HidServiceState(
    val isRegistered: Boolean = false,
    val isAirMouseActive: Boolean = false,
    val connectedDeviceName: String? = null,
    val connectedAddress: String? = null,
    val isDragging: Boolean = false,
    val scrollMode: Boolean = false,
    val lastGestureLabel: String = "Bereit"
)

/**
 * Foreground-Service für das native Bluetooth HID Maus-Profil auf Wear OS.
 * Verbindet die Galaxy Watch 7 direkt mit dem Samsung Galaxy S25 (ohne Handy-App).
 */
@SuppressLint("MissingPermission")
class BluetoothHidMouseService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): BluetoothHidMouseService = this@BluetoothHidMouseService
    }

    private val binder = LocalBinder()
    private val executor = Executors.newSingleThreadExecutor()

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var hidDevice: BluetoothHidDevice? = null
    private var connectedHost: BluetoothDevice? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var config = MouseConfig()
    private lateinit var motionEngine: AirMouseSensorEngine
    private lateinit var pinchDetector: PinchGestureDetector

    private val _state = MutableStateFlow(HidServiceState())
    val state: StateFlow<HidServiceState> = _state.asStateFlow()

    private var activeButtons = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Bereit für Galaxy S25"))

        val btManager = getSystemService(BluetoothManager::class.java)
        bluetoothAdapter = btManager?.adapter

        motionEngine = AirMouseSensorEngine(this, config) { dx, dy, wheel ->
            sendHidPacket(activeButtons, dx, dy, wheel)
        }
        pinchDetector = PinchGestureDetector(this, config) { event ->
            handlePinchEvent(event)
        }

        bluetoothAdapter?.getProfileProxy(this, profileListener, BluetoothProfile.HID_DEVICE)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        stopAirMouse()
        hidDevice?.unregisterApp()
        bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice)
        executor.shutdown()
        super.onDestroy()
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = proxy as BluetoothHidDevice
                registerHidApp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null
                connectedHost = null
                _state.value = _state.value.copy(
                    isRegistered = false,
                    connectedDeviceName = null,
                    connectedAddress = null
                )
            }
        }
    }

    private fun registerHidApp() {
        val sdp = BluetoothHidDeviceAppSdpSettings(
            config.deviceName,
            "Galaxy Watch 7 AirMouse & Pinch HID",
            "Watch7 AirMouse",
            BluetoothHidDevice.SUBCLASS1_MOUSE,
            HidDescriptor.MOUSE_REPORT_DESCRIPTOR
        )
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800,
            9,
            0,
            11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        hidDevice?.registerApp(sdp, null, qos, executor, hidCallback)
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            _state.value = _state.value.copy(isRegistered = registered)
            if (registered && pluggedDevice != null) {
                hidDevice?.connect(pluggedDevice)
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedHost = device
                    _state.value = _state.value.copy(
                        connectedDeviceName = device.name ?: "Galaxy S25",
                        connectedAddress = device.address,
                        lastGestureLabel = "Verbunden mit ${device.name ?: "Host"}"
                    )
                    startAirMouse()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connectedHost?.address == device.address) {
                        connectedHost = null
                        stopAirMouse()
                        _state.value = _state.value.copy(
                            connectedDeviceName = null,
                            connectedAddress = null,
                            lastGestureLabel = "Getrennt"
                        )
                    }
                }
            }
        }
    }

    fun getPairedDevices(): List<BluetoothDevice> {
        return bluetoothAdapter?.bondedDevices?.toList().orEmpty()
    }

    fun connectToHost(device: BluetoothDevice) {
        hidDevice?.connect(device)
    }

    fun startAirMouse() {
        if (_state.value.isAirMouseActive) return
        acquireWakeLock()
        motionEngine.start()
        pinchDetector.start()
        _state.value = _state.value.copy(isAirMouseActive = true)
    }

    fun stopAirMouse() {
        motionEngine.stop()
        pinchDetector.stop()
        activeButtons = 0
        releaseWakeLock()
        _state.value = _state.value.copy(isAirMouseActive = false, isDragging = false)
    }

    fun toggleScrollMode() {
        val next = !motionEngine.scrollModeActive
        motionEngine.scrollModeActive = next
        _state.value = _state.value.copy(scrollMode = next)
    }

    fun updateSensitivity(newSensitivity: Float) {
        config = config.copy(sensitivity = newSensitivity.coerceIn(0.5f, 4.0f))
        motionEngine.updateConfig(config)
    }

    private fun handlePinchEvent(event: PinchEvent) {
        val action = when (event) {
            PinchEvent.SINGLE_PINCH -> config.singlePinchAction
            PinchEvent.DOUBLE_PINCH -> config.doublePinchAction
            PinchEvent.HOLD_START -> config.holdPinchAction
            PinchEvent.HOLD_END -> {
                activeButtons = 0
                sendHidPacket(0, 0, 0, 0)
                _state.value = _state.value.copy(isDragging = false, lastGestureLabel = "Losgelassen")
                return
            }
        }
        executeGestureAction(action)
    }

    fun triggerManualClick(rightClick: Boolean = false) {
        executeGestureAction(if (rightClick) GestureAction.RIGHT_CLICK else GestureAction.LEFT_CLICK)
    }

    private fun executeGestureAction(action: GestureAction) {
        when (action) {
            GestureAction.LEFT_CLICK -> {
                sendClickPulse(HidDescriptor.BUTTON_LEFT)
                _state.value = _state.value.copy(lastGestureLabel = "Pinch → Linksklick")
            }
            GestureAction.RIGHT_CLICK -> {
                sendClickPulse(HidDescriptor.BUTTON_RIGHT)
                _state.value = _state.value.copy(lastGestureLabel = "Doppel-Pinch → Rechtsklick")
            }
            GestureAction.DRAG_TOGGLE -> {
                val nowDragging = (activeButtons and HidDescriptor.BUTTON_LEFT) == 0
                activeButtons = if (nowDragging) HidDescriptor.BUTTON_LEFT else 0
                sendHidPacket(activeButtons, 0, 0, 0)
                _state.value = _state.value.copy(
                    isDragging = nowDragging,
                    lastGestureLabel = if (nowDragging) "Ziehen aktiv" else "Abgelegt"
                )
            }
            GestureAction.BACK_BUTTON -> {
                sendClickPulse(HidDescriptor.BUTTON_RIGHT)
                _state.value = _state.value.copy(lastGestureLabel = "Zurück")
            }
            GestureAction.SCROLL_MODE -> {
                toggleScrollMode()
                _state.value = _state.value.copy(lastGestureLabel = "Scroll-Modus umgeschaltet")
            }
            GestureAction.RECENTER -> {
                _state.value = _state.value.copy(lastGestureLabel = "Sensor neu kalibriert")
            }
        }
    }

    private fun sendClickPulse(buttonMask: Int) {
        sendHidPacket(buttonMask, 0, 0, 0)
        sendHidPacket(0, 0, 0, 0)
    }

    private fun sendHidPacket(buttons: Int, dx: Int, dy: Int, wheel: Int) {
        val host = connectedHost ?: return
        val device = hidDevice ?: return
        val report = HidDescriptor.buildMouseReport(buttons, dx, dy, wheel)
        device.sendReport(host, HidDescriptor.REPORT_ID_MOUSE, report)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Watch7AirMouse::HidSensorLock")
        wakeLock?.acquire(30 * 60 * 1000L)
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Watch7 AirMouse HID",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(config.deviceName)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "watch7_airmouse_hid"
        private const val NOTIFICATION_ID = 7001
    }
}
