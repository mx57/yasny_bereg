package com.example.sensors

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class WearableTelemetryState(
    val isScanning: Boolean = false,
    val isConnected: Boolean = false,
    val connectedDeviceName: String? = null,
    val currentHeartRateBpm: Int = 0,
    val currentHrvRmssdMs: Int = 0,
    val currentStressIndex: Int = 0,
    val statusMessage: String = "Готов к поиску Bluetooth-пульсометра или ручному замеру",
    val discoveredDevices: List<DiscoveredBleDevice> = emptyList()
)

data class DiscoveredBleDevice(
    val name: String,
    val address: String
)

/**
 * Reads pulse from Bluetooth Low Energy (BLE) devices using the standard GATT Heart Rate profile.
 * HRV is calculated only when actual RR intervals are transmitted; no stress score is inferred.
 */
class BleHeartRateManager(private val context: Context) {

    private val _state = MutableStateFlow(WearableTelemetryState())
    val state: StateFlow<WearableTelemetryState> = _state.asStateFlow()

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private var activeGatt: BluetoothGatt? = null
    private val recentRrIntervalsMs = ArrayDeque<Int>(32)

    /** Главный поток: BLE-callback-и приходят там же, гонок на stopScan не возникает. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Таймаут сканирования: SCAN_MODE_LOW_LATENCY без остановки жжёт батарею.
     * Через 30 секунд поиск останавливается автоматически (аудит 4.3).
     */
    private val scanTimeoutRunnable = Runnable {
        if (_state.value.isScanning) {
            stopScan()
            _state.value = _state.value.copy(
                statusMessage = if (_state.value.discoveredDevices.isEmpty()) {
                    "Поиск остановлен автоматически через 30 секунд: устройства с профилем пульса не найдены. Используйте секундомер пульса или ручной ввод."
                } else {
                    "Поиск остановлен автоматически через 30 секунд. Выберите найденное устройство из списка."
                }
            )
        }
    }

    companion object {
        val HEART_RATE_SERVICE_UUID: UUID =
            UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT_CHAR_UUID: UUID =
            UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CLIENT_CHARACTERISTIC_CONFIG_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Сканирование в LOW_LATENCY больше 30 секунд не нужно и жжёт батарею. */
        private const val SCAN_TIMEOUT_MS = 30_000L

        fun calculateRmssdFromRrIntervals(rrIntervals: List<Int>): Int {
            if (rrIntervals.size < 3) return 0
            val diffsSquared = rrIntervals.zipWithNext { a, b -> (b - a).toDouble() * (b - a).toDouble() }
            return sqrt(diffsSquared.average()).roundToInt().coerceAtLeast(0)
        }

        /** BLUETOOTH_SCAN/CONNECT are dangerous permissions on Android 12+; older versions grant them at install. */
        fun hasRuntimePermissions(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            // device.name and device.address can throw SecurityException if permissions were revoked mid-scan.
            runCatching {
                val device = result.device ?: return
                val name = device.name ?: "BLE Браслет (${device.address.takeLast(5)})"
                val currentList = _state.value.discoveredDevices
                if (currentList.none { it.address == device.address }) {
                    _state.value = _state.value.copy(
                        discoveredDevices = currentList + DiscoveredBleDevice(name, device.address),
                        statusMessage = "Найдено устройств: ${currentList.size + 1}. Нажмите для подключения."
                    )
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Не удалось запустить BLE-поиск (код $errorCode). Проверьте, включен ли Bluetooth."
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        if (!hasRuntimePermissions(context)) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Нет разрешения на Bluetooth. Нажмите кнопку поиска ещё раз и разрешите доступ в диалоге Android."
            )
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Bluetooth отключен или недоступен на устройстве. Вы можете внести замер пульса вручную или использовать секундомер пульса ниже."
            )
            return
        }

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Сканер Bluetooth LE недоступен. Используйте быстрый замер пульса или ручной ввод."
            )
            return
        }

        try {
            val filter = ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(HEART_RATE_SERVICE_UUID))
                .build()
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            _state.value = _state.value.copy(
                isScanning = true,
                discoveredDevices = emptyList(),
                statusMessage = "Поиск носимых пульсометров и фитнес-браслетов (профиль Heart Rate 0x180D)..."
            )
            scanner.startScan(listOf(filter), settings, scanCallback)
            mainHandler.postDelayed(scanTimeoutRunnable, SCAN_TIMEOUT_MS)
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                isScanning = false,
                statusMessage = "Ошибка запуска BLE-сканера: ${e.localizedMessage ?: "Проверьте разрешения"}"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        mainHandler.removeCallbacks(scanTimeoutRunnable)
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(
            isScanning = false,
            statusMessage = if (_state.value.discoveredDevices.isEmpty()) {
                "Поиск завершен. Если у вас нет BLE-датчика с открытым профилем пульса, используйте секундомер пульса или ручной ввод."
            } else {
                "Поиск завершен. Выберите устройство из списка."
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String) {
        stopScan()
        if (!hasRuntimePermissions(context)) {
            _state.value = _state.value.copy(
                statusMessage = "Нет разрешения на подключение Bluetooth. Разрешите доступ и попробуйте снова."
            )
            return
        }
        runCatching {
            val device = bluetoothAdapter?.getRemoteDevice(address) ?: return
            _state.value = _state.value.copy(
                statusMessage = "Подключение к ${device.name ?: address}..."
            )
            activeGatt?.close()
            activeGatt = device.connectGatt(context, false, gattCallback)
        }.onFailure { e ->
            _state.value = _state.value.copy(
                isConnected = false,
                connectedDeviceName = null,
                statusMessage = "Не удалось подключиться: ${e.localizedMessage ?: "проверьте разрешения и Bluetooth"}"
            )
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        // Разрешения BLUETOOTH_CONNECT проверяются в connectToDevice перед
        // connectGatt; эти колбэки вызываются только после него.
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            runCatching {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    recentRrIntervalsMs.clear()
                    _state.value = _state.value.copy(
                        isConnected = true,
                        connectedDeviceName = gatt.device.name ?: gatt.device.address,
                        statusMessage = "Подключено: ${gatt.device.name ?: gatt.device.address}. Чтение телеметрии..."
                    )
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    _state.value = _state.value.copy(
                        isConnected = false,
                        connectedDeviceName = null,
                        statusMessage = "Носимое устройство отключено."
                    )
                    // Освобождаем GATT-ресурсы сразу: незакрытое соединение
                    // остаётся висеть в системе (аудит 4.3).
                    gatt.close()
                    if (activeGatt === gatt) {
                        activeGatt = null
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            runCatching {
                val service = gatt.getService(HEART_RATE_SERVICE_UUID)
                val characteristic = service?.getCharacteristic(HEART_RATE_MEASUREMENT_CHAR_UUID)
                if (characteristic != null) {
                    gatt.setCharacteristicNotification(characteristic, true)
                    val descriptor = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG_UUID)
                    if (descriptor != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            // API 33+: перегрузка с явным значением; старый сеттер устарел.
                            gatt.writeDescriptor(
                                descriptor,
                                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(descriptor)
                        }
                    }
                } else {
                    _state.value = _state.value.copy(
                        statusMessage = "Устройство подключено, но профиль пульса (0x180D) на нём не найден. Попробуйте другой датчик или ручной ввод."
                    )
                }
            }
        }

        @Deprecated("Deprecated in Java")
        @SuppressLint("MissingPermission")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            // Android 12 и ниже: фреймворк вызывает устаревшую перегрузку.
            if (characteristic.uuid == HEART_RATE_MEASUREMENT_CHAR_UUID) {
                parseHeartRateMeasurement(characteristic.value)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            // API 33+ (Android 13+): фреймворк вызывает эту перегрузку.
            // Без неё уведомления о пульсе могут не приходить на новых устройствах.
            if (characteristic.uuid == HEART_RATE_MEASUREMENT_CHAR_UUID) {
                parseHeartRateMeasurement(value)
            }
        }
    }

    private fun parseHeartRateMeasurement(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        val flags = bytes[0].toInt()
        val isUint16 = (flags and 0x01) != 0
        val hasRrInterval = (flags and 0x10) != 0

        var offset = 1
        val bpm = if (isUint16 && bytes.size >= 3) {
            val v = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
            v
        } else if (bytes.size >= 2) {
            val v = bytes[offset].toInt() and 0xFF
            offset += 1
            v
        } else {
            return
        }

        // Energy expended field present?
        if ((flags and 0x08) != 0) {
            offset += 2
        }

        if (hasRrInterval) {
            while (offset + 1 < bytes.size) {
                val rawRr = (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
                val rrMs = (rawRr * 1000) / 1024
                if (rrMs in 300..2000) {
                    if (recentRrIntervalsMs.size >= 20) recentRrIntervalsMs.removeFirst()
                    recentRrIntervalsMs.addLast(rrMs)
                }
                offset += 2
            }
        }

        val hrv = calculateRmssdFromRrIntervals(recentRrIntervalsMs.toList())
        _state.value = _state.value.copy(
            currentHeartRateBpm = bpm,
            currentHrvRmssdMs = hrv,
            currentStressIndex = 0,
            statusMessage = if (hrv > 0) "Измерено с датчика: пульс $bpm уд/мин; RR-интервалы доступны (HRV не является диагнозом)." else "Измерен пульс $bpm уд/мин; этот датчик не передал достаточно RR-интервалов для оценки HRV."
        )
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        try {
            activeGatt?.disconnect()
            activeGatt?.close()
        } catch (_: Exception) {
        }
        activeGatt = null
        _state.value = _state.value.copy(
            isConnected = false,
            connectedDeviceName = null,
            statusMessage = "Устройство отключено."
        )
    }
}
