package com.spincyclecast.hub.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Whether the Ride Hub may scan and connect now: it holds [AndroidBikeRadio.PERMISSIONS] and Bluetooth is on. */
internal fun bluetoothReadiness(context: Context): RadioReadiness {
    val granted = AndroidBikeRadio.PERMISSIONS.all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
    return when {
        !granted -> RadioReadiness.PermissionNeeded
        context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled != true -> RadioReadiness.BluetoothOff
        else -> RadioReadiness.Ready
    }
}

/**
 * The bike over the platform's BLE stack. It never writes a characteristic:
 * the one write it makes is the Client Characteristic Configuration
 * descriptor of Indoor Bike Data, which is how a notification subscription
 * is made. No other service or characteristic is touched.
 *
 * Every call runs only after [readiness] says Ready (see [BikeConnection]),
 * so the Bluetooth permissions are held; a permission revoked mid-call ends
 * the flow and the connection loop asks again.
 */
@SuppressLint("MissingPermission")
class AndroidBikeRadio(context: Context) : BikeRadio {

    private val context = context.applicationContext

    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override fun readiness(): RadioReadiness = bluetoothReadiness(context)

    override fun scan(name: String): Flow<FoundDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val heard = result.scanRecord?.deviceName ?: result.device.name ?: return
                trySend(FoundDevice(result.device.address, heard))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("BLE scan failed: $errorCode"))
            }
        }
        // The bike leaves FTMS out of its Android advertisement, so it is found by name.
        val filters = listOf(ScanFilter.Builder().setDeviceName(name).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(filters, settings, callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    override fun connect(address: String): Flow<BikeLinkEvent> = callbackFlow {
        val device = adapter?.takeIf { BLUETOOTH_ADDRESS.matches(address) }?.getRemoteDevice(address)
        if (device == null) {
            close()
            return@callbackFlow
        }
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                when {
                    newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS ->
                        // The 26-byte frame needs more than the default 23-byte MTU.
                        if (!gatt.requestMtu(MTU)) gatt.discoverServices()
                    newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS -> close()
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                gatt.discoverServices()
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    close()
                    return
                }
                // FTMS without Indoor Bike Data, or without a way to subscribe to it, would
                // never send a reading, so it counts as proprietary-only rather than connected.
                val indoorBikeData = gatt.getService(Ftms.SERVICE)
                    ?.getCharacteristic(Ftms.INDOOR_BIKE_DATA)
                    ?.takeIf { it.getDescriptor(Ftms.CLIENT_CHARACTERISTIC_CONFIGURATION) != null }
                trySend(BikeLinkEvent.Connected(servesFtms = indoorBikeData != null))
                if (indoorBikeData != null) subscribe(gatt, indoorBikeData)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                if (characteristic.uuid == Ftms.INDOOR_BIKE_DATA) {
                    trySend(BikeLinkEvent.IndoorBikeDataFrame(value.copyOf()))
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
        }
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        awaitClose {
            gatt.disconnect()
            gatt.close()
        }
    }

    /** Turns on Indoor Bike Data notifications: the one subscription the Ride Hub makes. */
    private fun subscribe(gatt: BluetoothGatt, indoorBikeData: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(indoorBikeData, true)
        val configuration = indoorBikeData.getDescriptor(Ftms.CLIENT_CHARACTERISTIC_CONFIGURATION) ?: return
        val enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(configuration, enable)
        } else {
            @Suppress("DEPRECATION")
            configuration.value = enable
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(configuration)
        }
    }

    companion object {
        /** The runtime permissions the Ride Hub asks for to find and read the bike and the HR Strap. */
        val PERMISSIONS = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

        private const val MTU = 517
        private val BLUETOOTH_ADDRESS = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")
    }
}
