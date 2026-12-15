package com.example.sensors

import android.hardware.Sensor
import android.hardware.SensorEvent

interface SensorFusionPlugin {
    val pluginId: String
    val displayName: String
    fun supportsSensor(sensor: Sensor): Boolean
    fun onSensorEvent(event: SensorEvent): Pair<String, String>?
}

class EnvironmentalExtraSensorPlugin : SensorFusionPlugin {
    override val pluginId: String = "env_extra"
    override val displayName: String = "Environmental & Hinge Extras"

    override fun supportsSensor(sensor: Sensor): Boolean = when (sensor.type) {
        Sensor.TYPE_RELATIVE_HUMIDITY,
        Sensor.TYPE_HINGE_ANGLE,
        Sensor.TYPE_STATIONARY_DETECT,
        Sensor.TYPE_MOTION_DETECT,
        Sensor.TYPE_HEAD_TRACKER -> true
        else -> false
    }

    override fun onSensorEvent(event: SensorEvent): Pair<String, String>? {
        val value = event.values.firstOrNull() ?: return null
        return when (event.sensor.type) {
            Sensor.TYPE_RELATIVE_HUMIDITY -> "Humidity" to "${"%.0f".format(value)}%"
            Sensor.TYPE_HINGE_ANGLE -> "Hinge" to "${"%.0f".format(value)}°"
            Sensor.TYPE_STATIONARY_DETECT -> "Stationary" to if (value > 0.5f) "Locked" else "Moving"
            Sensor.TYPE_MOTION_DETECT -> "Motion" to if (value > 0.5f) "Active" else "Still"
            else -> event.sensor.name.take(16) to "${"%.2f".format(value)}"
        }
    }
}

class StepCounterPlugin : SensorFusionPlugin {
    override val pluginId: String = "step_counter"
    override val displayName: String = "Session Step Telemetry"

    private var baselineSteps: Float? = null

    override fun supportsSensor(sensor: Sensor): Boolean =
        sensor.type == Sensor.TYPE_STEP_COUNTER

    override fun onSensorEvent(event: SensorEvent): Pair<String, String>? {
        val total = event.values.firstOrNull() ?: return null
        val base = baselineSteps ?: total.also { baselineSteps = it }
        val delta = (total - base).toInt().coerceAtLeast(0)
        return "Session Steps" to delta.toString()
    }
}
