@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.UnsafeNumber::class)

package app.pocketkey.net

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.EAGAIN
import platform.posix.EINPROGRESS
import platform.posix.EINTR
import platform.posix.EWOULDBLOCK
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.INADDR_ANY
import platform.posix.IPPROTO_TCP
import platform.posix.IPPROTO_UDP
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SOCK_DGRAM
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_BROADCAST
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_REUSEADDR
import platform.posix.SO_REUSEPORT
import platform.posix.SO_SNDTIMEO
import platform.posix.accept
import platform.posix.addrinfo
import platform.posix.bind
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.getsockname
import platform.posix.getsockopt
import platform.posix.in6_addr
import platform.posix.in_addr
import platform.darwin.inet_ntop
import platform.darwin.inet_pton
import platform.posix.listen
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.recvfrom
import platform.posix.send
import platform.posix.sendto
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.timeval
import kotlinx.cinterop.IntVar
import kotlin.concurrent.Volatile
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.IFF_BROADCAST
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_UP
import kotlin.concurrent.AtomicInt

private fun swap16(p: Int): UShort = (((p and 0xff) shl 8) or ((p ushr 8) and 0xff)).toUShort()

private fun setInt(fd: Int, opt: Int, v: Int) = memScoped {
    val x = alloc<IntVar>(); x.value = v
    setsockopt(fd, SOL_SOCKET, opt, x.ptr, sizeOf<IntVar>().convert())
}

private fun setTimeo(fd: Int, opt: Int, ms: Int) = memScoped {
    val t = alloc<timeval>(); t.tv_sec = (ms / 1000).convert(); t.tv_usec = ((ms % 1000) * 1000).convert()
    setsockopt(fd, SOL_SOCKET, opt, t.ptr, sizeOf<timeval>().convert())
}

private fun MemScope.v4(host: String, port: Int): sockaddr_in? {
    val a = alloc<sockaddr_in>()
    a.sin_len = sizeOf<sockaddr_in>().convert(); a.sin_family = AF_INET.convert(); a.sin_port = swap16(port)
    if (inet_pton(AF_INET, host, a.sin_addr.ptr) != 1) return null
    return a
}

private fun ntop4(addr: CPointer<in_addr>): String = memScoped {
    val buf = allocArray<ByteVar>(64)
    inet_ntop(AF_INET, addr, buf, 64u)?.toKString() ?: ""
}

private fun pollFd(fd: Int, events: Int, ms: Int): Int = memScoped {
    val p = alloc<pollfd>(); p.fd = fd; p.events = events.toShort(); p.revents = 0
    poll(p.ptr, 1u, ms)
}

private class PConn(private val fd: Int, override val remoteHost: String, override val remotePort: Int) : Conn {
    init { setInt(fd, SO_NOSIGPIPE, 1) }
    @Volatile private var closed = false

    override fun write(b: ByteArray) {
        var off = 0
        b.usePinned { pin ->
            while (off < b.size) {
                val n = send(fd, pin.addressOf(off), (b.size - off).convert(), 0).toInt()
                if (n < 0) { if (errno == EINTR) continue; throw NetException("Verbindung unterbrochen") }
                off += n
            }
        }
    }

    override fun readFully(n: Int): ByteArray {
        val b = ByteArray(n); var off = 0
        if (n == 0) return b
        b.usePinned { pin ->
            while (off < n) {
                val r = recv(fd, pin.addressOf(off), (n - off).convert(), 0).toInt()
                when {
                    r > 0 -> off += r
                    r == 0 -> throw NetException("Verbindung geschlossen")
                    errno == EINTR -> {}
                    errno == EAGAIN || errno == EWOULDBLOCK -> throw NetException("Zeitüberschreitung")
                    else -> throw NetException("Lesefehler")
                }
            }
        }
        return b
    }

    override fun setTimeout(ms: Int) { setTimeo(fd, SO_RCVTIMEO, ms); setTimeo(fd, SO_SNDTIMEO, ms) }
    override fun close() { if (!closed) { closed = true; shutdown(fd, 2); close(fd) } }
}

actual object Net {
    actual fun listenTcp(port: Int): TcpServer? {
        fun open(p: Int): Int {
            val fd = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP); if (fd < 0) return -1
            setInt(fd, SO_REUSEADDR, 1)
            val ok = memScoped {
                val a = alloc<sockaddr_in>()
                a.sin_len = sizeOf<sockaddr_in>().convert(); a.sin_family = AF_INET.convert(); a.sin_port = swap16(p); a.sin_addr.s_addr = INADDR_ANY
                bind(fd, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0 && listen(fd, 16) == 0
            }
            if (!ok) { close(fd); return -1 }
            return fd
        }
        var fd = open(port)
        if (fd < 0) fd = open(0)
        if (fd < 0) return null
        val bound = memScoped {
            val a = alloc<sockaddr_in>(); val l = alloc<socklen_tVar>(); l.value = sizeOf<sockaddr_in>().convert()
            getsockname(fd, a.ptr.reinterpret(), l.ptr)
            (swap16(a.sin_port.toInt())).toInt()
        }
        val state = AtomicInt(0)
        return object : TcpServer {
            override val port = bound
            override fun accept(): Conn? {
                while (state.value == 0) {
                    val r = pollFd(fd, POLLIN, 1000)
                    if (state.value != 0) return null
                    if (r <= 0) { if (r < 0 && errno != EINTR) return null; continue }
                    val c = memScoped {
                        val a = alloc<sockaddr_in>(); val l = alloc<socklen_tVar>(); l.value = sizeOf<sockaddr_in>().convert()
                        val cfd = accept(fd, a.ptr.reinterpret(), l.ptr)
                        if (cfd < 0) null else PConn(cfd, ntop4(a.sin_addr.ptr), swap16(a.sin_port.toInt()).toInt())
                    }
                    if (c != null) return c
                }
                return null
            }
            override fun close() { if (state.compareAndSet(0, 1)) close(fd) }
        }
    }

    actual fun connect(host: String, port: Int, timeoutMs: Int): Conn {
        val ip = resolve(host).firstOrNull() ?: throw NetException("Gerät nicht erreichbar")
        val fd = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP)
        if (fd < 0) throw NetException("Kein Socket")
        val ok = memScoped {
            val a = v4(ip, port) ?: return@memScoped false
            val fl = fcntl(fd, F_GETFL, 0)
            fcntl(fd, F_SETFL, fl or O_NONBLOCK)
            val r = connect(fd, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
            val done = if (r == 0) true else if (errno != EINPROGRESS) false else {
                if (pollFd(fd, POLLOUT, timeoutMs) <= 0) false else {
                    val e = alloc<IntVar>(); val l = alloc<socklen_tVar>(); l.value = sizeOf<IntVar>().convert()
                    getsockopt(fd, SOL_SOCKET, SO_ERROR, e.ptr, l.ptr) == 0 && e.value == 0
                }
            }
            fcntl(fd, F_SETFL, fl)
            done
        }
        if (!ok) { close(fd); throw NetException("Gerät nicht erreichbar") }
        return PConn(fd, ip, port)
    }

    actual fun openUdp(port: Int): UdpSocket? {
        val fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP); if (fd < 0) return null
        setInt(fd, SO_REUSEADDR, 1); setInt(fd, SO_REUSEPORT, 1); setInt(fd, SO_BROADCAST, 1)
        setTimeo(fd, SO_RCVTIMEO, 1000)
        val ok = memScoped {
            val a = alloc<sockaddr_in>()
            a.sin_len = sizeOf<sockaddr_in>().convert(); a.sin_family = AF_INET.convert(); a.sin_port = swap16(port); a.sin_addr.s_addr = INADDR_ANY
            bind(fd, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0
        }
        if (!ok) { close(fd); return null }
        val state = AtomicInt(0)
        return object : UdpSocket {
            override fun send(data: ByteArray, host: String, port: Int) {
                if (data.isEmpty() || state.value != 0) return
                memScoped {
                    val a = v4(host, port) ?: return
                    data.usePinned { sendto(fd, it.addressOf(0), data.size.convert(), 0, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) }
                }
            }
            override fun receive(buf: ByteArray): Datagram? {
                if (state.value != 0) throw NetException("geschlossen")
                return memScoped {
                    val a = alloc<sockaddr_in>(); val l = alloc<socklen_tVar>(); l.value = sizeOf<sockaddr_in>().convert()
                    val n = buf.usePinned { recvfrom(fd, it.addressOf(0), buf.size.convert(), 0, a.ptr.reinterpret(), l.ptr) }.toInt()
                    if (n < 0) {
                        if (state.value != 0) throw NetException("geschlossen")
                        null
                    } else Datagram(buf, n, ntop4(a.sin_addr.ptr))
                }
            }
            override val isClosed get() = state.value != 0
            override fun close() { if (state.compareAndSet(0, 1)) close(fd) }
        }
    }

    private fun ifaces(broadcast: Boolean): List<String> = memScoped {
        val out = linkedSetOf<String>()
        val head = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(head.ptr) != 0) return@memScoped emptyList()
        try {
            var p = head.value
            while (p != null) {
                val ifa = p.pointed
                val fl = ifa.ifa_flags.toInt()
                val addr = ifa.ifa_addr
                if (addr != null && addr.pointed.sa_family.toInt() == AF_INET && (fl and IFF_UP) != 0 && (fl and IFF_LOOPBACK) == 0) {
                    if (!broadcast) out += ntop4(addr.reinterpret<sockaddr_in>().pointed.sin_addr.ptr)
                    else if ((fl and IFF_BROADCAST) != 0) ifa.ifa_dstaddr?.let { out += ntop4(it.reinterpret<sockaddr_in>().pointed.sin_addr.ptr) }
                }
                p = ifa.ifa_next
            }
        } finally { freeifaddrs(head.value) }
        out.filter { it.isNotEmpty() && it != "0.0.0.0" }
    }

    actual fun broadcastTargets(): List<String> = (ifaces(true) + "255.255.255.255").distinct()

    actual fun localAddresses(): List<String> = ifaces(false)

    actual fun resolve(host: String): List<String> = memScoped {
        if (bytes(host)?.size == 4) return@memScoped listOf(host)
        val hints = alloc<addrinfo>(); hints.ai_family = AF_INET; hints.ai_socktype = SOCK_STREAM
        val res = alloc<CPointerVar<addrinfo>>()
        if (getaddrinfo(host, null, hints.ptr, res.ptr) != 0) return@memScoped emptyList()
        val out = mutableListOf<String>()
        try {
            var p = res.value
            while (p != null) {
                val ai = p.pointed
                ai.ai_addr?.let { if (it.pointed.sa_family.toInt() == AF_INET) out += ntop4(it.reinterpret<sockaddr_in>().pointed.sin_addr.ptr) }
                p = ai.ai_next
            }
        } finally { freeaddrinfo(res.value) }
        out.distinct()
    }

    private fun bytes(host: String): ByteArray? = memScoped {
        val h = host.substringBefore('%')
        val b4 = ByteArray(4)
        if (b4.usePinned { inet_pton(AF_INET, h, it.addressOf(0)) } == 1) return@memScoped b4
        val b6 = ByteArray(16)
        if (b6.usePinned { inet_pton(AF_INET6, h, it.addressOf(0)) } == 1) return@memScoped b6
        null
    }

    actual fun isLocal(host: String): Boolean = bytes(host)?.let { AddrRules.isLocal(it) } ?: false
}

@Suppress("unused") private val keepTypes = listOf(sizeOf<sockaddr>(), sizeOf<in6_addr>())
