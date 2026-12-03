package edu.virginia.cs4720.eta.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The phone's hardware step counter (TYPE_STEP_COUNTER).
 * It reports the total steps since the phone booted; callers subtract a starting value.
 */
class StepCounter(context: Context) {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    /** False on devices (and most emulators) without a step sensor. */
    val available: Boolean get() = sensor != null

    /** Total steps since boot, every time it changes. Emits nothing without a sensor or permission. */
    fun totals(): Flow<Long> = callbackFlow {
        val s = sensor
        val sm = sensorManager
        if (s == null || sm == null || !hasPermission(appContext)) {
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                trySend(event.values[0].toLong())
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sm.unregisterListener(listener) }
    }

    companion object {
        /** Android 10+ asks the user for "physical activity"; older versions don't. */
        fun hasPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED

        /** Permissions the route screens ask for: location, plus physical activity on Android 10+. */
        fun routePermissions(): Array<String> {
            val list = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) list.add(Manifest.permission.ACTIVITY_RECOGNITION)
            return list.toTypedArray()
        }

        /** Average adult stride, used only to estimate steps in the simulated demo walk. */
        const val DEFAULT_STRIDE_M = 0.75
    }
}

/**
 * Uses your step-learned walking pace instead of Google's average walker for walking trips.
 * Pace comes from routes you record (distance ÷ time, with steps giving your stride).
 */
fun RouteResult.personalized(mode: String, settings: Settings): RouteResult =
    if (mode == "walk" && settings.usePace && settings.walkPaceMps > 0.3 && distanceM > 0) {
        copy(durationSec = (distanceM / settings.walkPaceMps).toLong())
    } else this
