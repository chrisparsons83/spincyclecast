package com.spincyclecast.hub.telemetry

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The HR Strap over the platform's BLE stack, with no bonding. It never
 * writes a characteristic: the one write it makes is the Client Characteristic
 * Configuration descriptor of Heart Rate Measurement, which is how a
 * notification subscription is made. It also reads the Battery Level once.
 *
 * Every call runs only after [readiness] says Ready (see [StrapConnection]).
 */
@SuppressLint("MissingPermission")
class AndroidStrapRadio(context: Context) : StrapRadio {

    private val context = context.applicationContext

    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun readiness(): RadioReadiness = bluetoothReadiness(context)

    override fun scan(): Flow<FoundDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val heard = result.scanRecord?.deviceName ?: result.device.name ?: DEFAULT_NAME
                trySend(FoundDevice(result.device.address, heard))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("BLE scan failed: $errorCode"))
            }
        }
        // Straps advertise the Heart Rate service, so that is what they are found by.
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(HeartRate.SERVICE)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    override fun connect(address: String): Flow<StrapLinkEvent> = callbackFlow {
        val device = adapter?.takeIf { BLUETOOTH_ADDRESS.matches(address) }?.getRemoteDevice(address)
        if (device == null) {
            close()
            return@callbackFlow
        }
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                when {
                    newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS ->
                        gatt.discoverServices()
                    newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS -> close()
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val measurement = gatt.getService(HeartRate.SERVICE)?.getCharacteristic(HeartRate.MEASUREMENT)
                val subscribed = status == BluetoothGatt.GATT_SUCCESS && measurement != null && subscribe(gatt, measurement)
                // A device that can't send heart rate is no strap; the connection loop tries again.
                if (!subscribed) close()
            }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    close()
                    return
                }
                trySend(StrapLinkEvent.Connected)
                // GATT runs one operation at a time, so the battery is read after the subscription is made.
                gatt.getService(HeartRate.BATTERY_SERVICE)?.getCharacteristic(HeartRate.BATTERY_LEVEL)
                    ?.let { gatt.readCharacteristic(it) }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == HeartRate.MEASUREMENT) {
                    trySend(StrapLinkEvent.HeartRateMeasurementFrame(value.copyOf()))
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == HeartRate.BATTERY_LEVEL && value.isNotEmpty()) {
                    trySend(StrapLinkEvent.BatteryLevel((value[0].toInt() and 0xff).coerceAtMost(MAX_PERCENT)))
                }
            }

            /** Before Android 13 notifications arrive here, with the value on the characteristic. */
            @Deprecated("Replaced on Android 13 by the overload that carries the value")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                onCharacteristicChanged(gatt, characteristic, value)
            }

            /** Before Android 13 a read arrives here, with the value on the characteristic. */
            @Deprecated("Replaced on Android 13 by the overload that carries the value")
            override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                onCharacteristicRead(gatt, characteristic, value, status)
            }
        }
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        awaitClose {
            gatt.disconnect()
            gatt.close()
        }
    }

    /** Turns on Heart Rate Measurement notifications: the one subscription the Ride Hub makes; false when it can't be. */
    private fun subscribe(gatt: BluetoothGatt, measurement: BluetoothGattCharacteristic): Boolean {
        val configuration = measurement.getDescriptor(Ftms.CLIENT_CHARACTERISTIC_CONFIGURATION) ?: return false
        gatt.setCharacteristicNotification(measurement, true)
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(configuration, enable) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            configuration.value = enable
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(configuration)
        }
    }

    private companion object {
        const val DEFAULT_NAME = "Heart rate strap"
        const val MAX_PERCENT = 100
        val BLUETOOTH_ADDRESS = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")
    }
}
