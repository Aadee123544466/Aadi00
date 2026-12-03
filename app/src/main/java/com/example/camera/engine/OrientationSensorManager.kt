package com.example.camera.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.OrientationEventListener
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

class OrientationSensorManager(
    context: Context,
    private val onLevelChanged: (pitchDeg: Float, rollDeg: Float) -> Unit,
    private val onDiscreteOrientationChanged: (degrees: Int) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var smoothedPitch = 0f
    private var smoothedRoll = 0f

    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            val discrete = when {
                orientation >= 315 || orientation < 45 -> 0
                orientation in 45..134 -> 90
                orientation in 135..224 -> 180
                else -> 270
            }
            onDiscreteOrientationChanged(discrete)
        }
    }

    fun start() {
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else if (accelSensor != null) {
            sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
        }
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        orientationListener.disable()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                // Convert radians to degrees
                val pitch = Math.toDegrees(orientationAngles[1].toDouble()).toFloat()
                val roll = Math.toDegrees(orientationAngles[2].toDouble()).toFloat()
                emitSmoothed(pitch, roll)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val roll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                val pitch = Math.toDegrees(
                    atan2(az.toDouble(), kotlin.math.sqrt((ax * ax + ay * ay).toDouble()))
                ).toFloat()
                emitSmoothed(pitch, roll)
            }
        }
    }

    private fun emitSmoothed(rawPitch: Float, rawRoll: Float) {
        val alpha = 0.18f
        smoothedPitch += alpha * (rawPitch - smoothedPitch)
        smoothedRoll += alpha * (rawRoll - smoothedRoll)
        if (abs(smoothedPitch) < 0.05f) smoothedPitch = 0f
        if (abs(smoothedRoll) < 0.05f) smoothedRoll = 0f
        onLevelChanged(
            (smoothedPitch * 10f).roundToInt() / 10f,
            (smoothedRoll * 10f).roundToInt() / 10f
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
