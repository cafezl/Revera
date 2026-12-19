package com.music.spotui.data.api

import app.myspoti.extensions.SafeNet
import okhttp3.Dns
import okhttp3.Request
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class LyricsNetworkTest {
    @After fun reset() {
        SafeNet.localAccessAllowed = { false }
        LyricsApi.http.connectionPool.evictAll()
    }

    @Test fun lyricsSharePermissionAwareDnsAndRecheckCachedFakeIpBeforeConnecting() {
        val client = LyricsApi.http
        assertSame(SafeNet.SafeDns, client.dns)
        assertSame(SafeNet.client.dispatcher, client.dispatcher)
        assertSame(SafeNet.client.connectionPool, client.connectionPool)
        var vpn = true
        SafeNet.localAccessAllowed = { SafeNet.LocalAccessMode.VPN_ONLY.allows(vpn) }
        val address = InetAddress.getByName("240.0.0.12")
        val dns = SafeNet.CheckedDns(Dns { listOf(address) })
        assertEquals(listOf(address), dns.lookup("lrclib.net"))
        client.socketFactory.createSocket().use { socket ->
            vpn = false
            assertThrows(SafeNet.LocalAddress::class.java) {
                socket.connect(InetSocketAddress(address, 443), 100)
            }
            assertFalse(socket.isConnected)
        }
        assertThrows(SafeNet.LocalAddress::class.java) { dns.lookup("lrclib.net") }
    }

    @Test fun aPooledLyricsConnectionCannotSendRequestsAfterPermissionIsRevoked() {
        val requests = AtomicInteger()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 3_000
            val worker = thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 1_500
                        val reader = socket.getInputStream().bufferedReader()
                        while (reader.readLine() != null) {
                            while (reader.readLine()?.isNotEmpty() == true) { }
                            requests.incrementAndGet()
                            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray())
                            socket.getOutputStream().flush()
                        }
                    }
                } catch (_: SocketTimeoutException) { }
            }
            val client = LyricsApi.http.newBuilder()
                .dns(SafeNet.CheckedDns(Dns { listOf(InetAddress.getLoopbackAddress()) })).build()
            val request = Request.Builder().url("http://lyrics.example:${server.localPort}/").build()
            try {
                SafeNet.localAccessAllowed = { true }
                client.newCall(request).execute().use { assertEquals("ok", it.body.string()) }
                SafeNet.localAccessAllowed = { false }
                assertThrows(SafeNet.LocalAddress::class.java) { client.newCall(request).execute().close() }
            } finally {
                client.connectionPool.evictAll()
                worker.join(3_000)
            }
            assertFalse(worker.isAlive)
            assertEquals(1, requests.get())
        }
    }
}
