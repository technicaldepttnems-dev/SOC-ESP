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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class Esp32BleClient(private val context: Context) {
  private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  private val adapter: BluetoothAdapter? get() = btManager?.adapter
  private val mainHandler = Handler(Looper.getMainLooper())

  private val serviceUuid = UUID.fromString(Esp32Protocol.SERVICE_UUID)
  private val rxUuid = UUID.fromString(Esp32Protocol.CHAR_UUID_RX)
  private val txUuid = UUID.fromString(Esp32Protocol.CHAR_UUID_TX)
  private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

  private var gatt: BluetoothGatt? = null
  private var rxCharacteristic: BluetoothGattCharacteristic? = null
  private var isScanning = false
  private var activeDeviceName: String = Esp32Protocol.BLE_DEVICE_NAME
  private var activeDeviceAddress: String = ""

  private val discoveredMap = LinkedHashMap<String, BleDeviceItem>()

  private val _devices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
  val devices: StateFlow<List<BleDeviceItem>> = _devices.asStateFlow()

  private val _connectionState = MutableStateFlow<EspConnectionState>(EspConnectionState.Disconnected)
  val connectionState: StateFlow<EspConnectionState> = _connectionState.asStateFlow()

  private val _incomingAck = MutableSharedFlow<String>(extraBufferCapacity = 16)
  val incomingAck: SharedFlow<String> = _incomingAck.asSharedFlow()

  fun isBluetoothEnabled(): Boolean = try {
    adapter?.isEnabled == true
  } catch (_: SecurityException) {
    false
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
      val isMatch = advertisesHud || name.contains("CYD", ignoreCase = true) || name.contains("ESP32", ignoreCase = true)
      discoveredMap[address] = BleDeviceItem(
        name = name,
        address = address,
        rssi = result.rssi,
        isMapHud = isMatch,
      )
      _devices.value = discoveredMap.values.sortedWith(
        compareByDescending<BleDeviceItem> { it.isMapHud }.thenByDescending { it.rssi }
      )
    }

    override fun onScanFailed(errorCode: Int) {
      isScanning = false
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
    try {
      adapter?.bluetoothLeScanner?.stopScan(scanCallback)
    } catch (_: Exception) {
    }
    if (_connectionState.value is EspConnectionState.Scanning) {
      _connectionState.value = EspConnectionState.Disconnected
    }
  }

  private val gattCallback = object : BluetoothGattCallback() {
    @SuppressLint("MissingPermission")
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
      if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
        gatt.requestMtu(247)
      } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
        rxCharacteristic = null
        _connectionState.value = EspConnectionState.Disconnected
      } else if (status != BluetoothGatt.GATT_SUCCESS) {
        _connectionState.value = EspConnectionState.Error("Mất kết nối GATT ($status)")
      }
    }

    @SuppressLint("MissingPermission")
    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
      gatt.discoverServices()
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
      if (rx == null) {
        _connectionState.value = EspConnectionState.Error("Không khớp UUID MapHUD trên ESP32")
        return
      }
      rxCharacteristic = rx
      tx?.let { subscribeNotifications(gatt, it) }
      gatt.readRemoteRssi()
      _connectionState.value = EspConnectionState.Connected(
        name = activeDeviceName,
        address = activeDeviceAddress,
        transport = TransportMode.BLE,
      )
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
  fun connect(deviceItem: BleDeviceItem) {
    stopScan()
    disconnect()
    val bt = adapter ?: return
    activeDeviceName = deviceItem.name
    activeDeviceAddress = deviceItem.address
    _connectionState.value = EspConnectionState.Connecting(deviceItem.name)
    try {
      val device: BluetoothDevice = bt.getRemoteDevice(deviceItem.address)
      gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    } catch (_: SecurityException) {
      _connectionState.value = EspConnectionState.Error("Chưa cấp quyền kết nối Bluetooth")
    } catch (e: Exception) {
      _connectionState.value = EspConnectionState.Error(e.message ?: "Lỗi kết nối BLE")
    }
  }

  @SuppressLint("MissingPermission")
  fun sendJson(json: String): Boolean {
    val activeGatt = gatt ?: return false
    val rx = rxCharacteristic ?: return false
    val bytes = json.toByteArray(Charsets.UTF_8)
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activeGatt.writeCharacteristic(rx, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) ==
          android.bluetooth.BluetoothStatusCodes.SUCCESS
      } else {
        @Suppress("DEPRECATION")
        rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        @Suppress("DEPRECATION")
        rx.value = bytes
        @Suppress("DEPRECATION")
        activeGatt.writeCharacteristic(rx)
      }
    } catch (_: Exception) {
      false
    }
  }

  @SuppressLint("MissingPermission")
  fun disconnect() {
    try {
      gatt?.disconnect()
      gatt?.close()
    } catch (_: Exception) {
    }
    gatt = null
    rxCharacteristic = null
    if (_connectionState.value is EspConnectionState.Connected ||
      _connectionState.value is EspConnectionState.Connecting
    ) {
      _connectionState.value = EspConnectionState.Disconnected
    }
  }
}
