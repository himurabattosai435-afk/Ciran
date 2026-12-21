package com.example.ciran
import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import java.util.UUID

class CiranBleControl(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onConnectionRequest(deviceAddress: String)
        fun onConnectionResponse(accepted: Boolean)
        fun onControlError(message: String)
    }

    companion object {
        val SERVICE_UUID: UUID =
            UUID.fromString("0000c1a1-0000-1000-8000-00805f9b34fb")

        val REQUEST_UUID: UUID =
            UUID.fromString("0000c1a2-0000-1000-8000-00805f9b34fb")

        val RESPONSE_UUID: UUID =
            UUID.fromString("0000c1a3-0000-1000-8000-00805f9b34fb")

        val CLIENT_CONFIG_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val REQUEST_VALUE = "REQUEST"
        const val ACCEPT_VALUE = "ACCEPT"
        const val REJECT_VALUE = "REJECT"
    }

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE)
            as BluetoothManager

    private val adapter: BluetoothAdapter?
        get() = bluetoothManager.adapter

    private var advertiser: BluetoothLeAdvertiser? = null
    private var scanner: BluetoothLeScanner? = null

    private var gattServer: BluetoothGattServer? = null
    private var clientGatt: BluetoothGatt? = null

    private var responseCharacteristic: BluetoothGattCharacteristic? = null
    private var pendingDevice: BluetoothDevice? = null

    private var isAdvertising = false
    private var isScanning = false

    private val serviceId = ParcelUuid(SERVICE_UUID)

    private fun hasPermissions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }

        return context.checkSelfPermission(
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(
                Manifest.permission.BLUETOOTH_ADVERTISE
            ) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
    }

    fun start() {
        if (!hasPermissions()) {
            listener.onControlError("Bluetooth izinleri gerekli.")
            return
        }

        val bluetoothAdapter = adapter

        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            listener.onControlError("Bluetooth açık değil.")
            return
        }

        try {
            startGattServer()
            startAdvertising()
            startScanning()
        } catch (e: Exception) {
            listener.onControlError(
                e.message ?: "BLE kontrol sistemi başlatılamadı."
            )
        }
    }

    private fun startGattServer() {
        if (!hasPermissions()) return

        val service = BluetoothGattService(
            SERVICE_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )

        val requestCharacteristic = BluetoothGattCharacteristic(
            REQUEST_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        )

        responseCharacteristic = BluetoothGattCharacteristic(
            RESPONSE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    CLIENT_CONFIG_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or
                        BluetoothGattDescriptor.PERMISSION_WRITE
                )
            )
        }

        service.addCharacteristic(requestCharacteristic)
        service.addCharacteristic(responseCharacteristic)

        gattServer = bluetoothManager.openGattServer(
            context,
            serverCallback
        )

        gattServer?.addService(service)
    }

    private val serverCallback = object : BluetoothGattServerCallback() {

        override fun onConnectionStateChange(
            device: BluetoothDevice,
            status: Int,
            newState: Int
        ) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (pendingDevice?.address == device.address) {
                    pendingDevice = null
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (characteristic.uuid == REQUEST_UUID) {
                val message = value.toString(Charsets.UTF_8)

                if (message == REQUEST_VALUE) {
                    pendingDevice = device
                    listener.onConnectionRequest(device.address)
                }
            }

            if (responseNeeded) {
                try {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_SUCCESS,
                        offset,
                        null
                    )
                } catch (_: SecurityException) {
                }
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (descriptor.uuid == CLIENT_CONFIG_UUID) {
                @Suppress("DEPRECATION")
                descriptor.value = value
            }

            if (responseNeeded) {
                try {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_SUCCESS,
                        offset,
                        null
                    )
                } catch (_: SecurityException) {
                }
            }
        }
    }

    private fun startAdvertising() {
        if (!hasPermissions()) return

        advertiser = adapter?.bluetoothLeAdvertiser

        if (advertiser == null) {
            listener.onControlError("BLE reklamı desteklenmiyor.")
            return
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(
                AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
            )
            .setTxPowerLevel(
                AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM
            )
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val data = AdvertiseData.Builder()
            .addServiceUuid(serviceId)
            .setIncludeDeviceName(false)
            .build()

        advertiser?.startAdvertising(
            settings,
            data,
            advertiseCallback
        )
    }

    private val advertiseCallback = object : AdvertiseCallback() {

        override fun onStartSuccess(
            settingsInEffect: AdvertiseSettings?
        ) {
            isAdvertising = true
        }

        override fun onStartFailure(errorCode: Int) {
            isAdvertising = false
            listener.onControlError("BLE yayın hatası: $errorCode")
        }
    }

    private fun startScanning() {
        if (!hasPermissions()) return

        scanner = adapter?.bluetoothLeScanner

        if (scanner == null) return

        val filter = ScanFilter.Builder()
            .setServiceUuid(serviceId)
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanner?.startScan(
            listOf(filter),
            settings,
            scanCallback
        )

        isScanning = true
    }

    private val scanCallback = object : ScanCallback() {

        override fun onScanResult(
            callbackType: Int,
            result: ScanResult
        ) {
            // Cihaz bulunduğunda otomatik bağlantı kurulmaz.
            // Bağlantı yalnızca kullanıcı istek gönderdiğinde başlar.
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            listener.onControlError(
                "BLE kontrol tarama hatası: $errorCode"
            )
        }
    }

    fun sendConnectionRequest(deviceAddress: String) {
        if (!hasPermissions()) {
            listener.onControlError("Bluetooth izinleri gerekli.")
            return
        }

        try {
            val device = adapter?.getRemoteDevice(deviceAddress)

            if (device == null) {
                listener.onControlError("Cihaz bulunamadı.")
                return
            }

            connectToDevice(device)

        } catch (e: Exception) {
            listener.onControlError(
                e.message ?: "Bağlantı isteği gönderilemedi."
            )
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        if (!hasPermissions()) return

        if (clientGatt?.device?.address == device.address) {
            return
        }

        try {
            clientGatt?.close()

            clientGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                device.connectGatt(
                    context,
                    false,
                    clientCallback,
                    BluetoothDevice.TRANSPORT_LE
                )
            } else {
                device.connectGatt(
                    context,
                    false,
                    clientCallback
                )
            }

        } catch (e: Exception) {
            listener.onControlError(
                e.message ?: "BLE bağlantısı kurulamadı."
            )
        }
    }

    private val clientCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(
            gatt: BluetoothGatt,
            status: Int,
            newState: Int
        ) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!hasPermissions()) return
                gatt.discoverServices()
            }

            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                gatt.close()

                if (clientGatt == gatt) {
                    clientGatt = null
                }
            }
        }

        override fun onServicesDiscovered(
            gatt: BluetoothGatt,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            if (!hasPermissions()) return

            val service = gatt.getService(SERVICE_UUID) ?: return

            val characteristic =
                service.getCharacteristic(RESPONSE_UUID) ?: return

            val descriptor =
                characteristic.getDescriptor(CLIENT_CONFIG_UUID) ?: return

            try {
                gatt.setCharacteristicNotification(
                    characteristic,
                    true
                )

                @Suppress("DEPRECATION")
                descriptor.value =
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE

                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)

            } catch (e: Exception) {
                listener.onControlError(
                    e.message ?: "BLE bildirim ayarı yapılamadı."
                )
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid != CLIENT_CONFIG_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) return
            if (!hasPermissions()) return

            val characteristic = gatt
                .getService(SERVICE_UUID)
                ?.getCharacteristic(REQUEST_UUID)
                ?: return

            @Suppress("DEPRECATION")
            characteristic.value =
                REQUEST_VALUE.toByteArray(Charsets.UTF_8)

            characteristic.writeType =
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

            try {
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            } catch (e: Exception) {
                listener.onControlError(
                    e.message ?: "Bağlantı isteği yazılamadı."
                )
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid != RESPONSE_UUID) return

            val response =
                characteristic.value?.toString(Charsets.UTF_8)

            when (response) {
                ACCEPT_VALUE -> listener.onConnectionResponse(true)
                REJECT_VALUE -> listener.onConnectionResponse(false)
            }
        }
    }

    fun respondToRequest(accepted: Boolean) {
        if (!hasPermissions()) return

        val device = pendingDevice ?: return
        val characteristic = responseCharacteristic ?: return

        val response = if (accepted) {
            ACCEPT_VALUE
        } else {
            REJECT_VALUE
        }

        @Suppress("DEPRECATION")
        characteristic.value = response.toByteArray(Charsets.UTF_8)

        try {
            @Suppress("DEPRECATION")
            gattServer?.notifyCharacteristicChanged(
                device,
                characteristic,
                false
            )
        } catch (_: Exception) {
        }

        pendingDevice = null
    }

    fun stop() {
        if (!hasPermissions()) return

        try {
            if (isScanning) {
                scanner?.stopScan(scanCallback)
            }

            if (isAdvertising) {
                advertiser?.stopAdvertising(advertiseCallback)
            }

            clientGatt?.disconnect()
            clientGatt?.close()
            clientGatt = null

            gattServer?.close()
            gattServer = null

        } catch (_: Exception) {
        }

        isScanning = false
        isAdvertising = false
        pendingDevice = null
    }
}
