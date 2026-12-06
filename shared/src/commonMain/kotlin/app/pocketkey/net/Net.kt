package app.pocketkey.net

/** Blockierende TCP-Verbindung. */
interface Conn {
    val remoteHost: String
    val remotePort: Int
    fun write(b: ByteArray)
    /** Liest genau [n] Bytes oder wirft. */
    fun readFully(n: Int): ByteArray
    fun setTimeout(ms: Int)
    fun close()
}

interface TcpServer {
    val port: Int
    /** Wartet auf die nächste Verbindung, null wenn geschlossen. */
    fun accept(): Conn?
    fun close()
}

class Datagram(val data: ByteArray, val len: Int, val host: String)

interface UdpSocket {
    fun send(data: ByteArray, host: String, port: Int)
    /** Wartet höchstens ~1 s; null bei Zeitüberschreitung. Wirft, wenn geschlossen. */
    fun receive(buf: ByteArray): Datagram?
    val isClosed: Boolean
    fun close()
}

class NetException(msg: String) : Exception(msg)

/** Netzwerkzugriff der Plattform (JVM: java.net, iOS: POSIX-Sockets). */
expect object Net {
    fun listenTcp(port: Int): TcpServer?
    fun connect(host: String, port: Int, timeoutMs: Int): Conn
    fun openUdp(port: Int): UdpSocket?
    /** Broadcast-Adressen aller aktiven IPv4-Netze plus 255.255.255.255. */
    fun broadcastTargets(): List<String>
    /** Eigene IPv4-Adressen. */
    fun localAddresses(): List<String>
    /** Numerische Adressen zu einem Namen (oder der Adresse selbst). */
    fun resolve(host: String): List<String>
    /** Lokale/private Adresse (LAN, Link-Local, ULA, 100.64/10)? */
    fun isLocal(host: String): Boolean
}

/** Nachrichten mit 4-Byte-Längenpräfix. */
open class Framed(val conn: Conn) {
    fun sendRaw(b: ByteArray) {
        val h = ByteArray(4); val n = b.size
        h[0] = (n ushr 24).toByte(); h[1] = (n ushr 16).toByte(); h[2] = (n ushr 8).toByte(); h[3] = n.toByte()
        conn.write(h + b)
    }

    fun recvRaw(max: Int = MAX_FRAME): ByteArray {
        val h = conn.readFully(4)
        val n = ((h[0].toInt() and 0xff) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        if (n < 0 || n > max) throw NetException("Nachricht zu gross")
        return conn.readFully(n)
    }

    fun close() = runCatching { conn.close() }

    companion object { const val MAX_FRAME = 16 * 1024 * 1024 }
}

/** IPv4/IPv6-Text auf private Netze prüfen (gemeinsame Logik, Plattform liefert nur Bytes). */
object AddrRules {
    fun isLocal(b: ByteArray): Boolean {
        fun u(i: Int) = b[i].toInt() and 0xff
        return when (b.size) {
            4 -> u(0) == 10 || u(0) == 127 || (u(0) == 172 && u(1) in 16..31) || (u(0) == 192 && u(1) == 168) ||
                (u(0) == 169 && u(1) == 254) || (u(0) == 100 && (u(1) and 0xc0) == 64)
            16 -> (u(0) and 0xfe) == 0xfc || (u(0) == 0xfe && (u(1) and 0xc0) == 0x80) || b.copyOf(15).all { it == 0.toByte() } && u(15) == 1 ||
                (b.copyOf(10).all { it == 0.toByte() } && u(10) == 0xff && u(11) == 0xff && isLocal(b.copyOfRange(12, 16)))
            else -> false
        }
    }
}
