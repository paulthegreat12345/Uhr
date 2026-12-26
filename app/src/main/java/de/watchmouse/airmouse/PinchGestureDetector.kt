package de.watchmouse.airmouse

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.abs
import kotlin.math.sqrt

enum class PinchEvent {
    SINGLE_PINCH,
    DOUBLE_PINCH,
    HOLD_START,
    HOLD_END
}

/**
 * Erkennt das Zusammenführen von Daumen und Zeigefinger (Pinch-to-Click) auf der Galaxy Watch 7.
 * Isoliert den charakteristischen kurzen Sehnen-Mikroimpuls (15–40 ms) über
 * TYPE_LINEAR_ACCELERATION (Hochpassfilter + Jerk-Analyse) bei gleichzeitiger
 * Unterdrückung normaler Hand- und Armbewegungen über das Gyroskop.
 */
class PinchGestureDetector(
    context: Context,
    private var config: MouseConfig,
    private val onPinchEvent: (PinchEvent) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val linearAccel = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val handler = Handler(Looper.getMainLooper())

    private val vibrator: Vibrator = if (android.os.Build.VERSION.SDK_INT >= 31) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    private var prevAx = 0f
    private var prevAy = 0f
    private var prevAz = 0f
    private var currentGyroMag = 0f
    private var lastPeakTimeMs = 0L
    private var pendingSingleRunnable: Runnable? = null

    fun updateConfig(newConfig: MouseConfig) {
        config = newConfig
    }

    fun start() {
        linearAccel?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        pendingSingleRunnable?.let { handler.removeCallbacks(it) }
        pendingSingleRunnable = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                currentGyroMag = sqrt(gx * gx + gy * gy + gz * gz)
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> analyzePinchImpulse(event)
        }
    }

    private fun analyzePinchImpulse(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]

        // Jerk-Differenz isoliert den scharfen Finger-Snap von langsamer Handbewegung
        val jx = ax - prevAx
        val jy = ay - prevAy
        val jz = az - prevAz
        prevAx = ax
        prevAy = ay
        prevAz = az

        val impulseG = sqrt(jx * jx + jy * jy + jz * jz) / SensorManager.GRAVITY_EARTH
        val nowMs = event.timestamp / 1_000_000L

        // Schutz vor Fehlauslösung bei schnellen Armschwenks
        val armMotionPenalty = 1f + (currentGyroMag * 0.25f)
        val adaptiveThreshold = config.pinchThresholdG * armMotionPenalty

        if (impulseG >= adaptiveThreshold && abs(jz) > 0.8f && (nowMs - lastPeakTimeMs) > 135L) {
            lastPeakTimeMs = nowMs
            handleDetectedSnap()
        }
    }

    private fun handleDetectedSnap() {
        val existing = pendingSingleRunnable
        if (existing != null) {
            handler.removeCallbacks(existing)
            pendingSingleRunnable = null
            triggerHaptic(doublePulse = true)
            onPinchEvent(PinchEvent.DOUBLE_PINCH)
            return
        }

        val runnable = Runnable {
            pendingSingleRunnable = null
            triggerHaptic(doublePulse = false)
            onPinchEvent(PinchEvent.SINGLE_PINCH)
        }
        pendingSingleRunnable = runnable
        handler.postDelayed(runnable, config.doublePinchWindowMs)
    }

    private fun triggerHaptic(doublePulse: Boolean) {
        if (!config.hapticFeedback) return
        val effect = if (doublePulse) {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }
        vibrator.vibrate(effect)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
