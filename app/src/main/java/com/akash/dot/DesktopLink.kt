package com.akash.dot

import android.annotation.SuppressLint
import android.bluetooth.*
import android.app.Activity
import java.util.UUID
import java.util.concurrent.Executors

/** Only a selected, bonded laptop can receive explicit foreground commands. */
@SuppressLint("MissingPermission")
internal class DesktopLink(private val host: Activity, private val status: (String) -> Unit) {
    companion object {
        val id: UUID = UUID.fromString("39467888-08d9-46b1-a78a-00abc7703450")
        val commands = linkedMapOf("Next slide" to "next","Previous slide" to "prev",
            "Start presentation" to "present","End presentation" to "escape",
            "Open Calculator" to "calc","Open Notepad" to "notes","Open browser" to "browser",
            "Show PC health" to "health","Lock Windows" to "lock")
        fun resolve(raw: String): String? = commands.entries.firstOrNull {
            it.key.equals(raw.trim(),true) || it.value.equals(raw.trim(),true)
        }?.value
    }

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var closed = false
    private fun report(s: String) = host.runOnUiThread { if (!closed) status(s) }

    fun listen(target: BluetoothDevice) {
        val adapter = host.getSystemService(BluetoothManager::class.java)!!.adapter
        require(target in adapter.bondedDevices)
        status("Waiting for Windows · 90 seconds")
        executor.execute {
            runCatching {
                adapter.listenUsingRfcommWithServiceRecord("Dot Desktop",id).use {
                    server = it
                    if (closed) return@execute
                    val peer = it.accept(90000)
                    socket = peer
                    if (closed || peer.remoteDevice != target || peer.remoteDevice.bondState != BluetoothDevice.BOND_BONDED) {
                        peer.close()
                        error("Unpaired")
                    }
                    peer.outputStream.write("DOT35\n".toByteArray())
                    report("Connected to selected laptop")
                }
            }.onFailure { report("Connection failed · choose laptop again") }
        }
    }
    fun send(command: String) {
        require(command in commands.values)
        val peer = socket
        if (closed || peer?.isConnected != true) return status("Connect Windows first")
        executor.execute {
            if (closed) return@execute
            runCatching {
                peer.outputStream.write((command + "\n").toByteArray())
                report("Sent · $command")
            }.onFailure { report("Disconnected · reconnect Windows") }
        }
    }
    fun close() {
        closed = true
        runCatching { server?.close() }
        runCatching { socket?.close() }
        executor.shutdownNow()
    }
}
