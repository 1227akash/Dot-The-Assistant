package com.akash.dot

import android.annotation.SuppressLint
import android.bluetooth.*
import android.app.Activity
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Only a selected, bonded laptop can receive explicit foreground commands. */
@SuppressLint("MissingPermission")
internal class DesktopLink(private val host: Activity, private val status: (String) -> Unit) {
    companion object {
        val id: UUID = UUID.fromString("39467888-08d9-46b1-a78a-00abc7703450")
        val commands = linkedMapOf("Next slide" to "next","Previous slide" to "prev",
            "Start presentation" to "present","End presentation" to "escape",
            "Open Calculator" to "calc","Open Notepad" to "notes","Open browser" to "browser",
            "Show PC health" to "health","Lock Windows" to "lock")
        fun acknowledgement(code: Int, action: String) = when (code) {
            'K'.code -> "Windows accepted · $action"
            'F'.code -> "Focus PowerPoint or Impress and try again"
            'E'.code -> "Windows could not run · $action"
            else -> null
        }
        fun resolve(raw: String): String? = commands.entries.firstOrNull {
            it.key.equals(raw.trim().trimEnd('.', '!', '।'),true) || it.value.equals(raw.trim().trimEnd('.', '!', '।'),true)
        }?.value
    }

    private val executor = Executors.newScheduledThreadPool(3)
    private class Request(val command: String)
    private val pending = AtomicReference<Request?>(null)
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var closed = false
    @Volatile var ready = false
        private set

    private fun report(s: String) = host.runOnUiThread { if (!closed) status(s) }

    fun listen(target: BluetoothDevice) {
        val adapter = host.getSystemService(BluetoothManager::class.java)!!.adapter
        require(target in adapter.bondedDevices)
        status("Waiting for Windows · 90 seconds")
        executor.execute {
            var error = "Connection failed · choose laptop again"
            try {
                val peer = adapter.listenUsingRfcommWithServiceRecord("Dot Desktop",id).use {
                    server = it
                    if (closed) return@execute
                    it.accept(90000)
                }
                socket = peer
                if (closed || peer.remoteDevice != target || peer.remoteDevice.bondState != BluetoothDevice.BOND_BONDED)
                    return@execute
                val watchdog = executor.schedule({ runCatching { peer.close() } },6,TimeUnit.SECONDS)
                peer.outputStream.write("DOT35\n".toByteArray())
                val input = peer.inputStream
                error = "No handshake · check the Windows companion version"
                if (input.read() != 'R'.code) return@execute
                watchdog.cancel(false)
                ready = true
                error = "Disconnected · reconnect Windows"
                report("Connected to selected laptop")
                while (!closed) {
                    val response = input.read()
                    if (response < 0) break
                    val sent = pending.getAndSet(null) ?: break
                    val message = acknowledgement(response,sent.command) ?: break
                    report(message)
                }
            } catch (_: Exception) {
                // Closing the page interrupts both accept and read.
            } finally {
                ready = false
                runCatching { socket?.close() }
                report(error)
                executor.shutdownNow()
            }
        }
    }

    fun send(command: String) {
        require(command in commands.values)
        val peer = socket
        if (closed || !ready || peer == null) return status("Connect Windows first")
        // One unacknowledged action at most. Do not replay a command on reconnect.
        val request = Request(command)
        if (!pending.compareAndSet(null,request)) return status("Waiting for Windows")
        status("Sending · $command")
        runCatching {
            executor.schedule({
                if (pending.compareAndSet(request,null)) runCatching { peer.close() }
            },4,TimeUnit.SECONDS)
            executor.execute {
                if (!closed && ready) runCatching {
                    peer.outputStream.write((command + "\n").toByteArray())
                }.onFailure { runCatching { peer.close() } }
            }
        }.onFailure { status("Reconnect Windows") }
    }

    fun close() {
        closed = true
        ready = false
        runCatching { server?.close() }
        runCatching { socket?.close() }
        executor.shutdownNow()
        status("Disconnected")
    }
}
