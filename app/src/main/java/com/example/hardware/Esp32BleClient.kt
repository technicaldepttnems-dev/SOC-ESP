package com.example.hardware

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.model.BleDeviceItem
import com.example.model.Esp32Protocol
import com.example.model.EspConnectionState
import com.example.model.TransportMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque
import java.util.UUID

class Esp32BleClient(private val context: Context) {
  private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  private val adapter: BluetoothAdapter? get() = btManager?.adapter
  private val mainHandler = Handler(Looper.getMainLooper())

  private val serviceUuid = UUID.fromString(Esp32Protocol.SERVICE_UUID)
  private val rxUuid = UUID.fromString(Esp32Protocol.CHAR_UUID_RX)
  private val txUuid = UUID.fromString(Esp32Protocol.CHAR_UUID_TX)
  private val otaDataUuid = UUID.fromString(Esp32Protocol.CHAR_UUID_OTA_DATA)
  private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

  private var gatt: BluetoothGatt? = null
  private var rxCharacteristic: BluetoothGattCharacteristic? = null
  private var otaDataCharacteristic: BluetoothGattCharacteristic? = null
  @Volatile
  private var otaWriteAck: CompletableDeferred<Boolean>? = null
  private var isScanning = false
  private var activeDeviceName: String = Esp32Protocol.BLE_DEVICE_NAME
  private var activeDeviceAddress: String = ""
  private var negotiatedMtu: Int = 23

  // Reliability: serialized GATT write queue + auto-reconnect + RSSI keepalive
  private val writeQueue = ArrayDeque<ByteArray>()
  private var isWriting = false
  private var writeWatchdogRunnable: Runnable? = null
  private var userDisconnected = false
  private var reconnectAttempt = 0
  private var reconnectRunnable: Runnable? = null
  private var rssiPollRunnable: Runnable? = null
  private var servicesReadySent = false

  @Volatile
  var autoReconnectEnabled: Boolean = true

  private val hubPrefs = context.getSharedPreferences("esp_hub", Context.MODE_PRIVATE)
  @Volatile
  private var autoScanPending = false

  /** Bỏ trạng thái "người dùng đã ngắt" để tự nối lại. */
  fun allowAutoConnect() {
    userDisconnected = false
    reconnectAttempt = 0
  }

  @SuppressLint("MissingPermission")
  fun autoConnect() {
    val state = _connectionState.value
    if (!autoReconnectEnabled || userDisconnected || !isBluetoothEnabled()) return
    if (isScanning || state is EspConnectionState.Connected || state is EspConnectionState.Connecting) return
    val address = hubPrefs.getString("address", null)
    if (address != null && reconnectAttempt < 2) {
      val name = hubPrefs.getString("name", null) ?: Esp32Protocol.BLE_DEVICE_NAME
      mainHandler.post { connectInternal(name, address) }
    } else {
      autoScanPending = true
      mainHandler.post { startScan() }
    }
  }

  private val discoveredMap = LinkedHashMap<String, BleDeviceItem>()

  private val _devices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
  val devices: StateFlow<List<BleDeviceItem>> = _devices.asStateFlow()

  private val _connectionState = MutableStateFlow<EspConnectionState>(EspConnectionState.Disconnected)
  val connectionState: StateFlow<EspConnectionState> = _connectionState.asStateFlow()

  private val _incomingAck = MutableSharedFlow<String>(extraBufferCapacity = 24)
  val incomingAck: SharedFlow<String> = _incomingAck.asSharedFlow()

  fun isBluetoothEnabled(): Boolean = try {
    adapter?.isEnabled == true
  } catch (_: SecurityException) {
    false
  }

  fun hasSavedTarget(): Boolean = activeDeviceAddress.isNotBlank()

  fun hasOtaCharacteristic(): Boolean = (gatt != null && otaDataCharacteristic != null)

  fun otaChunkSize(): Int = (negotiatedMtu - 3).coerceIn(20, 240)

  @SuppressLint("MissingPermission")
  fun setHighPriority(enabled: Boolean) {
    try {
      gatt?.requestConnectionPriority(
        if (enabled) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED
      )
    } catch (_: Exception) {
    }
  }

  private val scanCallback = object : ScanCallback() {
    @SuppressLint("MissingPermission")
    override fun onScanResult(callbackType: Int, result: ScanResult) {
      val device = result.device ?: return
      val address = device.address ?: return
      val name = try {
        result.scanRecord?.deviceName ?: device.name ?: "BLE Device"
      } catch (_: SecurityException) {
        "BLE Device"
      }
      val advertisesHud = result.scanRecord?.serviceUuids?.any { it.uuid == serviceUuid } == true
      val isAutoMatch = advertisesHud ||
        name.equals(Esp32Protocol.BLE_DEVICE_NAME, ignoreCase = true) ||
        name.contains("MapHUD", ignoreCase = true) ||
        name.contains("REPINAV", ignoreCase = true) ||
        name.contains("CYD", ignoreCase = true)
      val isMatch = isAutoMatch || name.contains("ESP32", ignoreCase = true)
      discoveredMap[address] = BleDeviceItem(
        name = name,
        address = address,
        rssi = result.rssi,
        isMapHud = isMatch,
      )
      if (autoScanPending && isAutoMatch) {
        autoScanPending = false
        mainHandler.post { connect(BleDeviceItem(name, address, result.rssi, true)) }
      }
      _devices.value = discoveredMap.values.sortedWith(
        compareByDescending<BleDeviceItem> { it.isMapHud }.thenByDescending { it.rssi }
      )
    }

    override fun onScanFailed(errorCode: Int) {
      isScanning = false
      autoScanPending = false
      _connectionState.value = EspConnectionState.Error("Quét BLE lỗi (mã $errorCode)")
    }
  }

  @SuppressLint("MissingPermission")
  fun startScan() {
    val bt = adapter
    if (bt == null || !bt.isEnabled) {
      _connectionState.value = EspConnectionState.Error("Hãy bật Bluetooth trên điện thoại")
      return
    }
    if (isScanning) return
    discoveredMap.clear()
    _devices.value = emptyList()
    try {
      val scanner = bt.bluetoothLeScanner ?: run {
        _connectionState.value = EspConnectionState.Error("Không tìm thấy BLE Scanner")
        return
      }
      val settings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .build()
      scanner.startScan(null, settings, scanCallback)
      isScanning = true
      if (_connectionState.value !is EspConnectionState.Connected) {
        _connectionState.value = EspConnectionState.Scanning
      }
      mainHandler.postDelayed({ stopScan() }, 12_000L)
    } catch (_: SecurityException) {
      _connectionState.value = EspConnectionState.Error("Chưa cấp quyền quét Bluetooth")
    }
  }

  @SuppressLint("MissingPermission")
  fun stopScan() {
    if (!isScanning) return
    isScanning = false
    autoScanPending = false
    try {
      adapter?.bluetoothLeScanner?.stopScan(scanCallback)
    } catch (_: Exception) {
    }
    if (_connectionState.value is EspConnectionState.Scanning) {
      _connectionState.value = EspConnectionState.Disconnected
    }
  }

  private fun clearWriteQueue() {
    synchronized(writeQueue) {
      writeQueue.clear()
      isWriting = false
    }
    writeWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
    writeWatchdogRunnable = null
  }

  private fun cancelReconnect() {
    reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
    reconnectRunnable = null
  }

  private fun stopRssiPolling() {
    rssiPollRunnable?.let { mainHandler.removeCallbacks(it) }
    rssiPollRunnable = null
  }

  @SuppressLint("MissingPermission")
  private fun startRssiPolling() {
    stopRssiPolling()
    val r = object : Runnable {
      override fun run() {
        val activeGatt = gatt ?: return
        if (_connectionState.value is EspConnectionState.Connected) {
          try {
            activeGatt.readRemoteRssi()
          } catch (_: Exception) {
          }
          mainHandler.postDelayed(this, 8_000L)
        }
      }
    }
    rssiPollRunnable = r
    mainHandler.postDelayed(r, 8_000L)
  }

  private fun scheduleReconnect(reason: String? = null) {
    if (userDisconnected || !autoReconnectEnabled || activeDeviceAddress.isBlank()) return
    cancelReconnect()
    val delays = longArrayOf(1500L, 2800L, 4500L, 7000L, 10000L)
    val delayMs = delays[reconnectAttempt.coerceAtMost(delays.lastIndex)]
    reconnectAttempt++
    val label = if (reason != null) "$activeDeviceName (tự nối lại...)" else "$activeDeviceName..."
    _connectionState.value = EspConnectionState.Connecting(label)
    val task = Runnable {
      if (!userDisconnected && autoReconnectEnabled && isBluetoothEnabled()) {
        if (reconnectAttempt >= 2 && activeDeviceAddress.isNotBlank()) {
          autoScanPending = true
          startScan()
        } else if (activeDeviceAddress.isNotBlank()) {
          connectInternal(activeDeviceName, activeDeviceAddress)
        }
      }
    }
    reconnectRunnable = task
    mainHandler.postDelayed(task, delayMs)
  }

  @SuppressLint("MissingPermission")
  private fun finishConnectedState(activeGatt: BluetoothGatt) {
    if (servicesReadySent) return
    servicesReadySent = true
    reconnectAttempt = 0
    hubPrefs.edit().putString("address", activeDeviceAddress).putString("name", activeDeviceName).apply()
    cancelReconnect()
    try {
      activeGatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED)
    } catch (_: Exception) {
    }
    _connectionState.value = EspConnectionState.Connected(
      name = activeDeviceName,
      address = activeDeviceAddress,
      transport = TransportMode.BLE,
    )
    startRssiPolling()
    drainNextWrite()
  }

  private val gattCallback = object : BluetoothGattCallback() {
    @SuppressLint("MissingPermission")
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
      if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
        servicesReadySent = false
        negotiatedMtu = 23
        mainHandler.post {
          try {
            gatt.requestMtu(247)
          } catch (_: Exception) {
            try {
              gatt.discoverServices()
            } catch (_: Exception) {
            }
          }
        }
      } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
        stopRssiPolling()
        clearWriteQueue()
        otaWriteAck?.complete(false)
        otaWriteAck = null
        rxCharacteristic = null
        otaDataCharacteristic = null
        servicesReadySent = false
        try {
          gatt.close()
        } catch (_: Exception) {
        }
        if (this@Esp32BleClient.gatt == gatt) {
          this@Esp32BleClient.gatt = null
        }
        if (userDisconnected || !autoReconnectEnabled) {
          _connectionState.value = EspConnectionState.Disconnected
        } else {
          scheduleReconnect("status=$status")
        }
      } else if (status != BluetoothGatt.GATT_SUCCESS) {
        stopRssiPolling()
        clearWriteQueue()
        otaWriteAck?.complete(false)
        otaWriteAck = null
        rxCharacteristic = null
        otaDataCharacteristic = null
        servicesReadySent = false
        try {
          gatt.disconnect()
          gatt.close()
        } catch (_: Exception) {
        }
        if (this@Esp32BleClient.gatt == gatt) {
          this@Esp32BleClient.gatt = null
        }
        if (userDisconnected || !autoReconnectEnabled) {
          _connectionState.value = EspConnectionState.Error("Mất kết nối GATT ($status)")
        } else {
          scheduleReconnect("err=$status")
        }
      }
    }

    @SuppressLint("MissingPermission")
    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS && mtu >= 23) {
        negotiatedMtu = mtu
      }
      mainHandler.post {
        try {
          gatt.discoverServices()
        } catch (_: Exception) {
        }
      }
    }

    @SuppressLint("MissingPermission")
    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
      if (status != BluetoothGatt.GATT_SUCCESS) {
        _connectionState.value = EspConnectionState.Error("Không đọc được dịch vụ GATT")
        return
      }
      val svc = gatt.getService(serviceUuid)
      val rx = svc?.getCharacteristic(rxUuid)
      val tx = svc?.getCharacteristic(txUuid)
      val ota = svc?.getCharacteristic(otaDataUuid)
      if (rx == null) {
        userDisconnected = true
        _connectionState.value = EspConnectionState.Error("Không khớp UUID MapHUD trên ESP32")
        return
      }
      rxCharacteristic = rx
      otaDataCharacteristic = ota
      if (tx != null) {
        subscribeNotifications(gatt, tx)
        // Safety fallback if phone never triggers onDescriptorWrite
        mainHandler.postDelayed({ finishConnectedState(gatt) }, 350L)
      } else {
        finishConnectedState(gatt)
      }
    }

    override fun onDescriptorWrite(
      gatt: BluetoothGatt,
      descriptor: BluetoothGattDescriptor,
      status: Int,
    ) {
      if (descriptor.uuid == cccdUuid) {
        mainHandler.post { finishConnectedState(gatt) }
      }
    }

    override fun onCharacteristicWrite(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      status: Int,
    ) {
      if (characteristic.uuid == otaDataUuid) {
        otaWriteAck?.complete(status == BluetoothGatt.GATT_SUCCESS)
        return
      }
      if (characteristic.uuid == rxUuid) {
        writeWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        writeWatchdogRunnable = null
        synchronized(writeQueue) {
          isWriting = false
        }
        drainNextWrite()
      }
    }

    override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        val current = _connectionState.value
        if (current is EspConnectionState.Connected && current.transport == TransportMode.BLE) {
          _connectionState.value = current.copy(rssi = rssi)
        }
      }
    }

    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
    ) {
      if (characteristic.uuid == txUuid) {
        _incomingAck.tryEmit(value.toString(Charsets.UTF_8))
      }
    }

    @Deprecated("Deprecated in Java")
    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
    ) {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == txUuid) {
        @Suppress("DEPRECATION")
        val bytes = characteristic.value ?: return
        _incomingAck.tryEmit(bytes.toString(Charsets.UTF_8))
      }
    }
  }

  @SuppressLint("MissingPermission")
  private fun subscribeNotifications(gatt: BluetoothGatt, tx: BluetoothGattCharacteristic) {
    try {
      gatt.setCharacteristicNotification(tx, true)
      val cccd = tx.getDescriptor(cccdUuid) ?: return
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
      } else {
        @Suppress("DEPRECATION")
        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        @Suppress("DEPRECATION")
        gatt.writeDescriptor(cccd)
      }
    } catch (_: SecurityException) {
    }
  }

  @SuppressLint("MissingPermission")
  private fun connectInternal(name: String, address: String) {
    val bt = adapter ?: return
    if (!bt.isEnabled) {
      _connectionState.value = EspConnectionState.Error("Hãy bật Bluetooth trên điện thoại")
      return
    }
    try {
      gatt?.disconnect()
      gatt?.close()
    } catch (_: Exception) {
    }
    gatt = null
    rxCharacteristic = null
    otaDataCharacteristic = null
    otaWriteAck?.complete(false)
    otaWriteAck = null
    servicesReadySent = false
    clearWriteQueue()

    activeDeviceName = name
    activeDeviceAddress = address
    _connectionState.value = EspConnectionState.Connecting(name)
    try {
      val device: BluetoothDevice = bt.getRemoteDevice(address)
      gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    } catch (_: SecurityException) {
      _connectionState.value = EspConnectionState.Error("Chưa cấp quyền kết nối Bluetooth")
    } catch (e: Exception) {
      _connectionState.value = EspConnectionState.Error(e.message ?: "Lỗi kết nối BLE")
    }
  }

  fun connect(deviceItem: BleDeviceItem) {
    stopScan()
    cancelReconnect()
    userDisconnected = false
    reconnectAttempt = 0
    connectInternal(deviceItem.name, deviceItem.address)
  }

  fun canSendSinglePacket(byteLen: Int): Boolean =
    gatt != null && rxCharacteristic != null && negotiatedMtu >= byteLen + 3

  /** Sends a compact single-MTU binary frame (magic 0xA5) using WRITE_TYPE_NO_RESPONSE. */
  fun sendBinaryPacket(bytes: ByteArray): Boolean {
    if (!canSendSinglePacket(bytes.size)) return false
    synchronized(writeQueue) {
      if (writeQueue.size > 16) {
        writeQueue.clear()
        isWriting = false
      }
      writeQueue.addLast(bytes)
    }
    drainNextWrite()
    return true
  }

  fun sendJson(json: String): Boolean {
    if (gatt == null || rxCharacteristic == null) return false
    val framed = if (json.endsWith("\n")) json else "$json\n"
    val allBytes = framed.toByteArray(Charsets.UTF_8)
    val chunkSize = (negotiatedMtu - 3).coerceIn(20, 240)

    synchronized(writeQueue) {
      // Keep queue bounded so rapid GPS updates never lag behind
      if (writeQueue.size > 16) {
        writeQueue.clear()
        isWriting = false
      }
      var offset = 0
      while (offset < allBytes.size) {
        val end = (offset + chunkSize).coerceAtMost(allBytes.size)
        writeQueue.addLast(allBytes.copyOfRange(offset, end))
        offset = end
      }
    }
    drainNextWrite()
    return true
  }

  @SuppressLint("MissingPermission")
  private fun drainNextWrite() {
    val activeGatt = gatt ?: return
    val rx = rxCharacteristic ?: return
    val chunk: ByteArray
    synchronized(writeQueue) {
      if (isWriting || writeQueue.isEmpty()) return
      chunk = writeQueue.removeFirst()
      isWriting = true
    }

    val ok = try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activeGatt.writeCharacteristic(rx, chunk, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
          android.bluetooth.BluetoothStatusCodes.SUCCESS
      } else {
        @Suppress("DEPRECATION")
        rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        @Suppress("DEPRECATION")
        rx.value = chunk
        @Suppress("DEPRECATION")
        activeGatt.writeCharacteristic(rx)
      }
    } catch (_: Exception) {
      false
    }

    if (!ok) {
      synchronized(writeQueue) {
        isWriting = false
      }
      return
    }

    // Watchdog in case a WRITE_TYPE_NO_RESPONSE callback is delayed by the OS stack
    val wd = Runnable {
      synchronized(writeQueue) {
        isWriting = false
      }
      drainNextWrite()
    }
    writeWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
    writeWatchdogRunnable = wd
    mainHandler.postDelayed(wd, 180L)
  }

  @SuppressLint("MissingPermission")
  suspend fun writeOtaChunk(chunk: ByteArray): Boolean {
    val activeGatt = gatt ?: return false
    val ota = otaDataCharacteristic ?: return false
    val ack = CompletableDeferred<Boolean>()
    otaWriteAck = ack
    val started = try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activeGatt.writeCharacteristic(ota, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
          android.bluetooth.BluetoothStatusCodes.SUCCESS
      } else {
        @Suppress("DEPRECATION")
        ota.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION")
        ota.value = chunk
        @Suppress("DEPRECATION")
        activeGatt.writeCharacteristic(ota)
      }
    } catch (_: Exception) {
      false
    }
    if (!started) {
      otaWriteAck = null
      return false
    }
    val ok = withTimeoutOrNull(5000L) { ack.await() } ?: false
    if (otaWriteAck === ack) otaWriteAck = null
    return ok
  }

  @SuppressLint("MissingPermission")
  fun disconnect() {
    userDisconnected = true
    cancelReconnect()
    stopRssiPolling()
    clearWriteQueue()
    otaWriteAck?.complete(false)
    otaWriteAck = null
    try {
      gatt?.disconnect()
      gatt?.close()
    } catch (_: Exception) {
    }
    gatt = null
    rxCharacteristic = null
    otaDataCharacteristic = null
    servicesReadySent = false
    if (_connectionState.value is EspConnectionState.Connected ||
      _connectionState.value is EspConnectionState.Connecting
    ) {
      _connectionState.value = EspConnectionState.Disconnected
    }
  }
}
