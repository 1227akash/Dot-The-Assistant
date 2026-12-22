package com.akash.dot

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.*
import android.content.pm.PackageManager

/** HID Consumer Control only. No keyboard, mouse, scripts, or inbound commands. */
internal object MediaKeys {
    val names = listOf("Play / pause","Next track","Previous track","Volume up","Volume down","Mute")
    fun press(index: Int): ByteArray {
        require(index in names.indices)
        return byteArrayOf((1 shl index).toByte())
    }
    val descriptor = intArrayOf(
        0x05,0x0c,0x09,0x01,0xa1,0x01,
        0x15,0,0x25,1,0x75,1,0x95,6,
        0x09,0xcd,0x09,0xb5,0x09,0xb6,0x09,0xe9,0x09,0xea,0x09,0xe2,
        0x81,2,0x75,2,0x95,1,0x81,3,0xc0
    ).map { it.toByte() }.toByteArray()
}

@SuppressLint("MissingPermission") // Only after system permission and paired-device selection. Revocation closes the proxy.
internal class DotConnect(private val host: Activity, private val status: (String) -> Unit) : BluetoothProfile.ServiceListener {
    private val adapter = host.getSystemService(BluetoothManager::class.java)?.adapter
    private var device: BluetoothDevice? = null
    private var proxy: BluetoothHidDevice? = null
    private fun granted() = host.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
    fun paired(): List<BluetoothDevice> {
        check(granted())
        return adapter?.bondedDevices.orEmpty().filter { it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER }
    }
    fun open(target: BluetoothDevice) {
        check(granted() && target in paired())
        device = target
        status("Connecting…")
        if (adapter?.getProfileProxy(host,this,BluetoothProfile.HID_DEVICE) != true) status("HID profile unavailable")
    }
    override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
        if (device == null || !granted()) {
            adapter?.closeProfileProxy(profile,service)
            return
        }
        val hid = service as BluetoothHidDevice
        proxy = hid
        val sdp = BluetoothHidDeviceAppSdpSettings("Dot Connect","Media remote","Akash",0,MediaKeys.descriptor)
        val callback = object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(plugged: BluetoothDevice?, registered: Boolean) {
                val selected = device ?: return
                if (!registered || !granted() || !runCatching { hid.connect(selected) }.getOrDefault(false))
                    status("Cannot connect · check Bluetooth HID support")
            }
            override fun onConnectionStateChanged(remote: BluetoothDevice, state: Int) {
                if (remote != device) {
                    if(state==BluetoothProfile.STATE_CONNECTED) runCatching { hid.disconnect(remote) }
                    return
                }
                status(when(state) {
                    BluetoothProfile.STATE_CONNECTED -> "Connected"
                    BluetoothProfile.STATE_CONNECTING -> "Connecting…"
                    else -> "Disconnected"
                })
            }
        }
        if (!runCatching { hid.registerApp(sdp,null,null,host.mainExecutor,callback) }.getOrDefault(false)) status("HID unavailable")
    }
    override fun onServiceDisconnected(profile: Int) {
        proxy = null
        status("Disconnected")
    }
    fun press(index: Int) {
        val hid = proxy
        val selected = device
        if (!granted() || hid==null || selected==null || hid.getConnectionState(selected)!=BluetoothProfile.STATE_CONNECTED)
            return status("Connect a paired laptop first")
        val ok = hid.sendReport(selected,0,MediaKeys.press(index))
        val released = hid.sendReport(selected,0,byteArrayOf(0))
        if (!ok || !released) close()
    }
    fun close() {
        val selected = device
        device = null
        proxy?.let { hid ->
            runCatching { if (selected != null) hid.disconnect(selected) }
            runCatching { hid.unregisterApp() }
            runCatching { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE,hid) }
        }
        proxy = null
        status("Disconnected")
    }
}
