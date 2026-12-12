package com.pt2vhf.sattool.sensors

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.asin
import kotlin.math.atan2

/**
 * Device attitude expressed as true azimuth/elevation of two device axes, plus the raw rotation matrix
 * (device -> world East/North/Up) for AR projection.
 */
data class DeviceAttitude(
    /** Direction the back camera looks at. */
    val cameraAzDeg: Double,
    val cameraElDeg: Double,
    /** Direction the top edge of the phone points at. */
    val topAzDeg: Double,
    val topElDeg: Double,
    val rotation: FloatArray,
    /** SensorManager accuracy (0..3), 3 = high. */
    val accuracy: Int,
    val available: Boolean = true,
)

/**
 * Observes the rotation vector sensor. [declinationDeg] corrects magnetic to true north.
 */
@Composable
fun rememberDeviceAttitude(declinationDeg: Float): State<DeviceAttitude?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<DeviceAttitude?>(null) }
    DisposableEffect(declinationDeg) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (sensor == null) {
            state.value = DeviceAttitude(0.0, 0.0, 0.0, 0.0, FloatArray(9), 0, available = false)
            return@DisposableEffect onDispose { }
        }
        var accuracy = 3
        val r = FloatArray(9)
        // light low-pass filter on the matrix to calm jitter
        val smooth = FloatArray(9)
        var first = true
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(r, event.values)
                if (first) { r.copyInto(smooth); first = false } else {
                    for (i in 0 until 9) smooth[i] = smooth[i] + 0.25f * (r[i] - smooth[i])
                }
                val m = smooth
                // camera axis = -Z of device; top axis = +Y of device. World = (East, North, Up)
                val (caz, cel) = azEl(-m[2].toDouble(), -m[5].toDouble(), -m[8].toDouble(), declinationDeg)
                val (taz, tel) = azEl(m[1].toDouble(), m[4].toDouble(), m[7].toDouble(), declinationDeg)
                state.value = DeviceAttitude(caz, cel, taz, tel, m.copyOf(), accuracy)
            }

            override fun onAccuracyChanged(s: Sensor?, acc: Int) {
                accuracy = acc
            }
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }
    return state
}

private fun azEl(e: Double, n: Double, u: Double, declinationDeg: Float): Pair<Double, Double> {
    val norm = Math.sqrt(e * e + n * n + u * u).coerceAtLeast(1e-9)
    var az = Math.toDegrees(atan2(e, n)) + declinationDeg
    az = ((az % 360.0) + 360.0) % 360.0
    val el = Math.toDegrees(asin((u / norm).coerceIn(-1.0, 1.0)))
    return az to el
}

fun magneticDeclination(lat: Double, lon: Double, altM: Double): Float =
    GeomagneticField(lat.toFloat(), lon.toFloat(), altM.toFloat(), System.currentTimeMillis()).declination
