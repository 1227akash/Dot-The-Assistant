package com.akash.dot.skydive

import android.content.Intent
import android.os.Looper
import okhttp3.*
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LiveConnectionTest {
    private class Socket(val req: Request, val events: WebSocketListener) : WebSocket {
        var cancelled = false
        override fun request() = req
        override fun queueSize() = 0L
        val sent = mutableListOf<String>()
        override fun send(text: String) = sent.add(text)
        override fun send(bytes: ByteString) = true
        override fun close(code: Int, reason: String?) = true
        override fun cancel() { cancelled = true }
        fun fail() = events.onFailure(this, IOException(), null)
    }

    @Test fun onlyCurrentUnmutedTranscriptsReachLive() {
        val service = Robolectric.buildService(SkydiveForeground::class.java).create()
        val windows = Robolectric.buildService(SkydiveWindows::class.java).create()
        val live = GeminiSession(service.get(), windows.get(), Intent(), 320 to 480, "test", false, false)
        val socket = Socket(Request.Builder().url("https://example.org").build(), object : WebSocketListener() {})
        val loop = shadowOf(Looper.getMainLooper())
        // Bypass Android audio hardware. Exercise the actual main-thread handoff and socket serialization.
        fun field(key: String, value: Any) {
            live.javaClass.getDeclaredField(key).apply { isAccessible = true }.set(live, value)
        }
        val submit = live.javaClass.getDeclaredMethod("submitSpeech", WebSocket::class.java,
            java.lang.Long.TYPE, String::class.java).apply { isAccessible = true }
        try {
            field("ws", socket)
            field("micEnabled", true)
            field("setupReady", true)
            submit.invoke(live, socket, 0L, "आज मौसम कैसा है?")
            loop.idle()
            val input = org.json.JSONObject(socket.sent.single()).getJSONObject("realtimeInput")
            assertEquals("आज मौसम कैसा है?", input.getString("text"))
            assertFalse(input.has("audio"))
            live.setRecording(false) {}
            submit.invoke(live, socket, 1L, "muted")
            loop.idle()
            field("micEnabled", true)
            submit.invoke(live, socket, 0L, "stale")
            field("ws", Socket(socket.req, socket.events))
            submit.invoke(live, socket, 1L, "old connection")
            loop.idle()
            assertEquals(1, socket.sent.size)
        } finally {
            live.close()
            windows.destroy()
            service.destroy()
        }
    }

    @Test fun offlineLaunchHandoffTimeoutAndStop() {
        val service = Robolectric.buildService(SkydiveForeground::class.java).create()
        val windows = Robolectric.buildService(SkydiveWindows::class.java).create()
        val sockets = mutableListOf<Socket>()
        var online = false
        val factory = object : WebSocket.Factory {
            override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket =
                Socket(request, listener).also { sockets.add(it) }
        }
        val live = GeminiSession(service.get(), windows.get(), Intent(), 320 to 480,
            "test", false, false, factory, { online })
        val loop = shadowOf(Looper.getMainLooper())
        try {
            live.start()
            loop.idleFor(90,TimeUnit.SECONDS)
            assertTrue(sockets.isEmpty())
            online = true
            repeat(3) { live.networkChanged() }
            loop.idleFor(20,TimeUnit.SECONDS)
            assertFalse(sockets.single().cancelled)
            online = false
            live.networkChanged()
            assertTrue(sockets.single().cancelled)
            online = true
            live.networkChanged()
            sockets.first().fail()
            loop.idleFor(3,TimeUnit.SECONDS)
            assertEquals(2,sockets.size)
            assertFalse(sockets.last().cancelled)
            loop.idleFor(44,TimeUnit.SECONDS)
            assertTrue(sockets[1].cancelled)
            assertEquals(3,sockets.size)
            sockets.last().fail()
            loop.idle()
            live.close()
            live.networkChanged()
            loop.idleFor(2,TimeUnit.MINUTES)
            assertEquals(3,sockets.size)
        } finally {
            live.close()
            windows.destroy()
            service.destroy()
        }
    }
}
