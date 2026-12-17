package app.myspoti.extensions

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

class LocalAccessTest {
    @After fun reset() {
        SafeNet.localAccessAllowed = { false }
        SafeNet.client.connectionPool.evictAll()
    }

    @Test fun modesRequireExplicitPermissionAndVpnWhenSelected() {
        assertFalse(SafeNet.LocalAccessMode.BLOCK.allows(false))
        assertFalse(SafeNet.LocalAccessMode.BLOCK.allows(true))
        assertFalse(SafeNet.LocalAccessMode.VPN_ONLY.allows(false))
        assertTrue(SafeNet.LocalAccessMode.VPN_ONLY.allows(true))
        assertTrue(SafeNet.LocalAccessMode.ALWAYS.allows(false))
    }

    @Test fun fakeIpDnsIsAllowedOnlyWhileVpnPermissionApplies() {
        var vpn = false
        SafeNet.localAccessAllowed = { SafeNet.LocalAccessMode.VPN_ONLY.allows(vpn) }
        val answer = listOf(InetAddress.getByName("240.0.0.10"))
        val dns = SafeNet.CheckedDns(Dns { answer })
        assertThrows(SafeNet.LocalAddress::class.java) { dns.lookup("music.example") }
        vpn = true
        assertEquals(answer, dns.lookup("music.example"))
        vpn = false
        assertThrows(SafeNet.LocalAddress::class.java) { dns.lookup("music.example") }
        assertThrows(SafeNet.LocalAddress::class.java) { SafeNet.checkUrlHost("192.168.0.1") }
    }

    @Test fun localAccessDoesNotGrantUnlistedPageHosts() {
        SafeNet.localAccessAllowed = { true }
        assertFalse(PageNetwork.allows("https://192.168.0.1/", "GET", listOf("other.example"), true, false))
        assertFalse(PageNetwork.allows("https://192.168.0.1/", "GET", listOf("192.168.0.1"), false, false))
        assertTrue(PageNetwork.allows("https://192.168.0.1/", "GET", listOf("192.168.0.1"), true, false))
    }

    @Test fun cachedAddressIsRecheckedBeforeTcpConnect() {
        SafeNet.localAccessAllowed = { true }
        SafeNet.client.socketFactory.createSocket().use { socket ->
            val cached = InetSocketAddress(InetAddress.getByName("192.168.0.1"), 80)
            SafeNet.localAccessAllowed = { false }
            assertThrows(SafeNet.LocalAddress::class.java) { socket.connect(cached, 100) }
            assertFalse(socket.isConnected)
        }
    }

    @Test fun pooledConnectionCannotSendAnotherRequestAfterPermissionIsRevoked() {
        val count = AtomicInteger()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 3000
            val worker = thread(isDaemon = true) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 1500
                        val reader = socket.getInputStream().bufferedReader()
                        while (reader.readLine() != null) {
                            while (reader.readLine()?.isNotEmpty() == true) { }
                            count.incrementAndGet()
                            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray())
                            socket.getOutputStream().flush()
                        }
                    }
                } catch (_: SocketTimeoutException) { }
            }
            val client = SafeNet.client.newBuilder().dns(Dns { listOf(InetAddress.getLoopbackAddress()) }).build()
            val request = Request.Builder().url("http://music.example:${server.localPort}/").build()
            SafeNet.localAccessAllowed = { true }
            client.newCall(request).execute().use { assertEquals("ok", it.body.string()) }
            SafeNet.localAccessAllowed = { false }
            assertThrows(SafeNet.LocalAddress::class.java) { client.newCall(request).execute().close() }
            worker.join(3000)
            assertFalse(worker.isAlive)
            assertEquals(1, count.get())
        }
    }
}
