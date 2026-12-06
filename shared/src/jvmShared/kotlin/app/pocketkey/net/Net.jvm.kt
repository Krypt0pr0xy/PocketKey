package app.pocketkey.net

import java.io.DataInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

private class JConn(val s: Socket) : Conn {
    private val inp = DataInputStream(s.getInputStream().buffered())
    private val out: OutputStream = s.getOutputStream().buffered()
    override val remoteHost: String = s.inetAddress.hostAddress ?: ""
    override val remotePort: Int = s.port
    override fun write(b: ByteArray) { synchronized(this) { out.write(b); out.flush() } }
    override fun readFully(n: Int): ByteArray = ByteArray(n).also { inp.readFully(it) }
    override fun setTimeout(ms: Int) { s.soTimeout = ms }
    override fun close() { runCatching { s.close() } }
}

actual object Net {
    actual fun listenTcp(port: Int): TcpServer? {
        val ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) } }
            .recoverCatching { ServerSocket(0) }.getOrNull() ?: return null
        return object : TcpServer {
            override val port = ss.localPort
            override fun accept(): Conn? = try { JConn(ss.accept()) } catch (_: Exception) { null }
            override fun close() { runCatching { ss.close() } }
        }
    }

    actual fun connect(host: String, port: Int, timeoutMs: Int): Conn {
        val s = Socket()
        try { s.connect(InetSocketAddress(InetAddress.getByName(host), port), timeoutMs) } catch (e: Exception) { s.close(); throw NetException(e.message ?: "Gerät nicht erreichbar") }
        return JConn(s)
    }

    actual fun openUdp(port: Int): UdpSocket? {
        val u = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(port)); soTimeout = 1000 }
        }.getOrNull() ?: return null
        return object : UdpSocket {
            override fun send(data: ByteArray, host: String, port: Int) { runCatching { u.send(DatagramPacket(data, data.size, InetAddress.getByName(host), port)) } }
            override fun receive(buf: ByteArray): Datagram? {
                val p = DatagramPacket(buf, buf.size)
                try { u.receive(p) } catch (_: SocketTimeoutException) { return null }
                return Datagram(buf, p.length, p.address.hostAddress ?: "")
            }
            override val isClosed get() = u.isClosed
            override fun close() { u.close() }
        }
    }

    actual fun broadcastTargets(): List<String> {
        val out = linkedSetOf<String>()
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) if (ia.address is Inet4Address) ia.broadcast?.hostAddress?.let { out += it }
            }
        }
        out += "255.255.255.255"
        return out.toList()
    }

    actual fun localAddresses(): List<String> = System.getProperty("pocketkey.docsAddress")?.let { listOf(it) } ?: runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress } }
    }.getOrDefault(emptyList())

    actual fun resolve(host: String): List<String> = runCatching { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrDefault(emptyList())

    actual fun isLocal(host: String): Boolean = runCatching {
        // Nur numerische Adressen (keine DNS-Abfrage für fremde Namen)
        if (!host.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' || it == '%' }) return false
        AddrRules.isLocal(InetAddress.getByName(host.substringBefore('%')).address)
    }.getOrDefault(false)
}
