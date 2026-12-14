package se.radiosyn.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import se.radiosyn.Scanner
import kotlin.math.sqrt

/** Magnetometern: synliggör magnetfält från jorden, magneter och elektronik. */
class FieldScanner : Scanner, SensorEventListener {
    val history = MutableStateFlow<List<Float>>(emptyList())
    val xyz = MutableStateFlow(floatArrayOf(0f, 0f, 0f))
    val available = MutableStateFlow(true)

    private var sm: SensorManager? = null
    private val buf = ArrayDeque<Float>()
    private var lastPush = 0L

    override fun start(ctx: Context) {
        val m = ctx.getSystemService(SensorManager::class.java) ?: return
        sm = m
        val s = m.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (s == null) { available.value = false; return }
        m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun stop() { sm?.unregisterListener(this) }

    override fun onSensorChanged(e: SensorEvent) {
        val (x, y, z) = Triple(e.values[0], e.values[1], e.values[2])
        buf.addLast(sqrt(x * x + y * y + z * z))
        while (buf.size > 300) buf.removeFirst()
        val now = System.currentTimeMillis()
        if (now - lastPush > 50) {
            lastPush = now
            history.value = buf.toList()
            xyz.value = floatArrayOf(x, y, z)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
