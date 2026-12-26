package de.watchmouse.airmouse

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Konvertiert Gyroskop- und Rotation-Vector-Daten der Galaxy Watch 7
 * in präzise, schwerkraftkompensierte Bluetooth-HID-Mausbewegungen (WearMouse / WowMouse Prinzip).
 */
class AirMouseSensorEngine(
    context: Context,
    private var config: MouseConfig,
    private val onCursorDelta: (dx: Int, dy: Int, wheel: Int) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val rotationMatrix = FloatArray(9)
    private var hasOrientation = false
    private var lastTimestampNs = 0L
    private var smoothDx = 0f
    private var smoothDy = 0f
    private var scrollAccumulator = 0f

    @Volatile
    var scrollModeActive: Boolean = false

    fun updateConfig(newConfig: MouseConfig) {
        config = newConfig
    }

    fun start() {
        lastTimestampNs = 0L
        smoothDx = 0f
        smoothDy = 0f
        scrollAccumulator = 0f
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        rotationVector?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                hasOrientation = true
            }
            Sensor.TYPE_GYROSCOPE -> processGyroscope(event)
        }
    }

    private fun processGyroscope(event: SensorEvent) {
        if (lastTimestampNs == 0L) {
            lastTimestampNs = event.timestamp
            return
        }
        val dtMs = ((event.timestamp - lastTimestampNs) / 1_000_000f).coerceIn(4f, 60f)
        lastTimestampNs = event.timestamp

        val gx = event.values[0]
        val gy = event.values[1]
        val gz = event.values[2]

        // Projektion der Winkelgeschwindigkeit auf Welt-Yaw (horizontal) & Pitch (vertikal),
        // damit sich der Zeiger unabhängig vom Armwinkel natürlich auf dem S25 bewegt.
        val yawRadSec: Float
        val pitchRadSec: Float
        if (hasOrientation) {
            yawRadSec = -(rotationMatrix[6] * gx + rotationMatrix[7] * gy + rotationMatrix[8] * gz)
            pitchRadSec = -(rotationMatrix[0] * gx + rotationMatrix[1] * gy + rotationMatrix[2] * gz)
        } else {
            yawRadSec = -gz
            pitchRadSec = -gx
        }

        if (scrollModeActive) {
            val twist = gy * config.scrollSpeed * (dtMs / 16.67f)
            scrollAccumulator += twist
            val wheelSteps = scrollAccumulator.roundToInt()
            if (wheelSteps != 0) {
                scrollAccumulator -= wheelSteps
                onCursorDelta(0, 0, wheelSteps.coerceIn(-6, 6))
            }
            return
        }

        val magnitude = hypot(yawRadSec.toDouble(), pitchRadSec.toDouble()).toFloat()
        if (magnitude < config.deadzoneRadSec) {
            val decay = (1f - config.smoothingAlpha) * 0.5f
            smoothDx *= decay
            smoothDy *= decay
            return
        }

        val effectiveMag = magnitude - config.deadzoneRadSec
        val scale = effectiveMag / magnitude
        val cleanYaw = yawRadSec * scale
        val cleanPitch = pitchRadSec * scale

        val accelGain = (effectiveMag + 1f).toDouble().pow((config.acceleration - 1f).toDouble()).toFloat()
        val wristSign = if (config.wristSide == WristSide.LEFT) 1f else -1f
        val verticalSign = if (config.invertVertical) -1f else 1f

        val baseGain = 9.5f * config.sensitivity * accelGain * (dtMs / 16.67f)
        val rawDx = cleanYaw * wristSign * baseGain
        val rawDy = cleanPitch * verticalSign * baseGain

        val alpha = config.smoothingAlpha.coerceIn(0.1f, 0.95f)
        smoothDx = smoothDx * (1f - alpha) + rawDx * alpha
        smoothDy = smoothDy * (1f - alpha) + rawDy * alpha

        val dx = smoothDx.roundToInt()
        val dy = smoothDy.roundToInt()
        if (dx != 0 || dy != 0) {
            onCursorDelta(dx, dy, 0)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
