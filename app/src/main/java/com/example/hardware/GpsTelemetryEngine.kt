package com.example.hardware

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.view.Display
import android.view.Surface
import com.example.model.GpsTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

class GpsTelemetryEngine(private val context: Context) : SensorEventListener {
  private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
  private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
  private val displayManager = context.getSystemService(DisplayManager::class.java)
  private val rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

  private val _telemetry = MutableStateFlow(GpsTelemetry())
  val telemetry: StateFlow<GpsTelemetry> = _telemetry.asStateFlow()

  private var tracking = false
  private var lastGpsBearing: Float? = null
  private var lastGpsSpeedMps: Float = 0f
  private var smoothCompassDeg: Float = 0f
  private var compassInitialized = false

  private val rotationMatrix = FloatArray(9)
  private val remappedMatrix = FloatArray(9)
  private val orientationAngles = FloatArray(3)

  private val locationListener = object : LocationListener {
    override fun onLocationChanged(location: Location) {
      val speedMps = if (location.hasSpeed()) location.speed else 0f
      lastGpsSpeedMps = speedMps
      if (location.hasBearing() && speedMps > 1.2f) {
        lastGpsBearing = (location.bearing + 360f) % 360f
      }
      val activeHeading = lastGpsBearing ?: smoothCompassDeg
      _telemetry.update {
        it.copy(
          hasFix = true,
          isTracking = true,
          latitude = location.latitude,
          longitude = location.longitude,
          speedKmh = (speedMps * 3.6f).coerceAtLeast(0f),
          headingDeg = activeHeading,
          accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
          altitudeMeters = if (location.hasAltitude()) location.altitude else null,
          sourceLabel = if (location.provider == LocationManager.GPS_PROVIDER) "GPS vệ tinh trực tiếp" else "Định vị mạng",
        )
      }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) {
      _telemetry.update { it.copy(sourceLabel = "GPS thiết bị đang tắt") }
    }
  }

  @SuppressLint("MissingPermission")
  fun start() {
    if (tracking) return
    tracking = true
    _telemetry.update { it.copy(isTracking = true, sourceLabel = "Đang dò tín hiệu GPS...") }

    rotationSensor?.let {
      sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
    }

    try {
      val lm = locationManager ?: return
      val hasGps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
      val hasNet = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
      if (hasGps) {
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 800L, 1f, locationListener, Looper.getMainLooper())
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let(locationListener::onLocationChanged)
      }
      if (hasNet) {
        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1500L, 3f, locationListener, Looper.getMainLooper())
        if (!hasGps) {
          lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let(locationListener::onLocationChanged)
        }
      }
      if (!hasGps && !hasNet) {
        _telemetry.update { it.copy(sourceLabel = "Hãy bật dịch vụ Vị trí (GPS)") }
      }
    } catch (_: SecurityException) {
      _telemetry.update { it.copy(isTracking = false, sourceLabel = "Chưa cấp quyền Vị trí") }
      tracking = false
    } catch (_: Exception) {
      _telemetry.update { it.copy(sourceLabel = "Không thể đọc cảm biến GPS") }
    }
  }

  fun stop() {
    if (!tracking) return
    tracking = false
    sensorManager?.unregisterListener(this)
    try {
      locationManager?.removeUpdates(locationListener)
    } catch (_: Exception) {
    }
    _telemetry.update { it.copy(isTracking = false) }
  }

  override fun onSensorChanged(event: SensorEvent) {
    if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)

    val displayRotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    val (axisX, axisY) = when (displayRotation) {
      Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
      Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
      Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
      else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
    }
    SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
    SensorManager.getOrientation(remappedMatrix, orientationAngles)
    val azimuthDeg = ((Math.toDegrees(orientationAngles[0].toDouble()).toFloat()) + 360f) % 360f

    if (!compassInitialized) {
      smoothCompassDeg = azimuthDeg
      compassInitialized = true
    } else {
      val delta = ((azimuthDeg - smoothCompassDeg + 540f) % 360f) - 180f
      if (abs(delta) > 0.35f) {
        smoothCompassDeg = (smoothCompassDeg + delta * 0.22f + 360f) % 360f
      }
    }

    // Use magnetometer compass smoothly while stationary; prefer GPS course when moving
    if (lastGpsSpeedMps < 1.2f) {
      _telemetry.update { it.copy(headingDeg = smoothCompassDeg) }
    }
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

  companion object {
    fun distanceAndBearing(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Pair<Float, Float> {
      val out = FloatArray(2)
      Location.distanceBetween(fromLat, fromLng, toLat, toLng, out)
      val bearing = (out[1] + 360f) % 360f
      return out[0] to bearing
    }
  }
}
