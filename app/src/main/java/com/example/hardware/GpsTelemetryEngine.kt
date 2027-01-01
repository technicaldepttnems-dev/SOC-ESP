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
  @Volatile
  private var simulatedOverrideActive = false
  @Volatile
  private var lastRealTelemetry: GpsTelemetry? = null

  val realTelemetrySnapshot: GpsTelemetry
    get() = lastRealTelemetry ?: if (simulatedOverrideActive) GpsTelemetry(isTracking = tracking) else _telemetry.value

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
      val realFix = GpsTelemetry(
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
      lastRealTelemetry = realFix
      if (!simulatedOverrideActive) {
        _telemetry.value = realFix
      }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) {
      val disabledLabel = "GPS thiết bị đang tắt"
      lastRealTelemetry = lastRealTelemetry?.copy(sourceLabel = disabledLabel)
      if (!simulatedOverrideActive) {
        _telemetry.update { it.copy(sourceLabel = disabledLabel) }
      }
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
      val lastGps = if (hasGps) lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null
      val lastNet = if (hasNet) lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) else null
      if (hasGps) {
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 800L, 1f, locationListener, Looper.getMainLooper())
      }
      if (hasNet) {
        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1500L, 3f, locationListener, Looper.getMainLooper())
      }
      val bestLast = when {
        lastGps != null && lastNet != null -> if (lastGps.time >= lastNet.time) lastGps else lastNet
        else -> lastGps ?: lastNet
      }
      bestLast?.let(locationListener::onLocationChanged)
      if (!hasGps && !hasNet) {
        tracking = false
        _telemetry.update { it.copy(isTracking = false, sourceLabel = "Hãy bật dịch vụ Vị trí (GPS)") }
      }
    } catch (_: SecurityException) {
      _telemetry.update { it.copy(isTracking = false, sourceLabel = "Chưa cấp quyền Vị trí") }
      tracking = false
    } catch (_: Exception) {
      tracking = false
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
    if (!simulatedOverrideActive && lastGpsSpeedMps < 1.2f) {
      lastRealTelemetry = lastRealTelemetry?.copy(headingDeg = smoothCompassDeg)
      _telemetry.update { it.copy(headingDeg = smoothCompassDeg) }
    }
  }

  /**
   * Temporarily feeds simulated route coordinates into the shared telemetry stream so every
   * screen and alert pipeline responds identically to live riding while keeping the latest real
   * hardware GPS fix safely preserved for immediate restoration.
   */
  fun setSimulatedFix(
    lat: Double,
    lon: Double,
    speedKmh: Float,
    headingDeg: Float,
    sourceLabel: String = "Mô phỏng GPS",
  ) {
    simulatedOverrideActive = true
    _telemetry.value = GpsTelemetry(
      hasFix = true,
      isTracking = true,
      latitude = lat,
      longitude = lon,
      speedKmh = speedKmh.coerceAtLeast(0f),
      headingDeg = ((headingDeg % 360f) + 360f) % 360f,
      accuracyMeters = 3f,
      altitudeMeters = lastRealTelemetry?.altitudeMeters,
      sourceLabel = sourceLabel,
    )
  }

  /** Stops simulated GPS override and immediately restores the latest real hardware GPS fix. */
  fun clearSimulatedFix() {
    if (!simulatedOverrideActive) return
    simulatedOverrideActive = false
    _telemetry.value = lastRealTelemetry ?: GpsTelemetry(
      hasFix = false,
      isTracking = tracking,
      sourceLabel = if (tracking) "Đang dò tín hiệu GPS..." else "Chưa có tín hiệu GPS",
    )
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
