package com.nearbywalkie.app

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/** One local network this phone is attached to (joined Wi-Fi, or its own hotspot). */
class LinkSpec(
    val local: Inet4Address,
    val prefix: Int,
    val broadcast: InetAddress,
    val key: String = local.hostAddress!!,
    /** Ties a socket to this network, so traffic does not leave over mobile data. */
    val bind: (DatagramSocket) -> Unit = {}
) {
    fun contains(a: InetAddress): Boolean {
        if (a !is Inet4Address) return false
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        return toInt(a) and mask == toInt(local) and mask
    }

    companion object {
        private fun toInt(a: InetAddress) = ByteBuffer.wrap(a.address).int

        fun broadcastOf(a: Inet4Address, prefix: Int): InetAddress {
            val host = if (prefix == 0) -1 else (-1 shl (32 - prefix)).inv()
            return InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(toInt(a) or host).array())
        }
    }
}

class Peer(
    val id: Long,
    val name: String,
    val channel: Int,
    val isBridge: Boolean,
    val address: InetAddress,
    val lastSeen: Long
)

/**
 * Finds other phones by UDP broadcast and exchanges voice with them by UDP unicast.
 * Unicast matters: Wi-Fi retransmits it, whereas broadcast frames are slow and lossy.
 */
class NetNode(
    private val id: Long,
    private val links: () -> List<LinkSpec>,
    private val onAudio: (Packet) -> Unit,
    private val onPeersChanged: () -> Unit,
    private val bindAddress: InetSocketAddress = InetSocketAddress(PORT),
    private val helloMs: Long = 2000
) {
    @Volatile var name = ""
    @Volatile var channel = 1
    @Volatile var isBridge = false
    @Volatile var linkCount = 0
        private set

    private class OpenLink(val spec: LinkSpec, val socket: DatagramSocket)

    private val peerMap = ConcurrentHashMap<Long, Peer>()
    @Volatile private var open: List<OpenLink> = emptyList()
    @Volatile private var running = false
    private var rx: DatagramSocket? = null
    private var threads: List<Thread> = emptyList()
    private val wake = Object()

    val peers: List<Peer> get() = peerMap.values.sortedBy { it.name.lowercase() }

    fun nameOf(id: Long) = peerMap[id]?.name ?: "Unknown"

    fun start() {
        val s = DatagramSocket(null as java.net.SocketAddress?)
        s.reuseAddress = true
        s.bind(bindAddress)
        rx = s
        running = true
        threads = listOf(
            Thread({ receiveLoop(s) }, "net-rx"),
            Thread({ helloLoop() }, "net-hello")
        ).onEach { it.start() }
    }

    /** Announce immediately, e.g. after a channel or network change. */
    fun announce() = synchronized(wake) { wake.notifyAll() }

    /** Says goodbye and closes the sockets. Returns at once; safe on the main thread. */
    fun stop() {
        running = false
        announce()
    }

    /** Sends voice to everyone on this channel. */
    fun sendAudio(burst: Int, seq: Int, body: ByteArray) {
        val data = Packet(Packet.AUDIO, channel, id, burst, seq, body).toBytes()
        for (p in peerMap.values) if (p.channel == channel) sendTo(p.address, data)
    }

    private fun hello(type: Int) =
        Packet(type, channel, id, if (isBridge) FLAG_BRIDGE else 0, 0, Packet.nameBytes(name)).toBytes()

    private fun sendTo(to: InetAddress, data: ByteArray) {
        val l = open.firstOrNull { it.spec.contains(to) } ?: open.firstOrNull() ?: return
        send(l, to, data)
    }

    private fun send(l: OpenLink, to: InetAddress, data: ByteArray) {
        // A network can vanish at any moment; the next refresh replaces the link.
        try { l.socket.send(DatagramPacket(data, data.size, to, PORT)) } catch (_: Exception) {}
    }

    private fun refreshLinks() {
        val wanted = links().associateBy { it.key }
        val kept = open.filter { it.spec.key in wanted && !it.socket.isClosed }
        val keptKeys = kept.map { it.spec.key }.toSet()
        val added = wanted.values.filter { it.key !in keptKeys }.mapNotNull { spec ->
            var s: DatagramSocket? = null
            try {
                s = DatagramSocket(null as java.net.SocketAddress?)
                s.broadcast = true
                spec.bind(s)
                if (!s.isBound) s.bind(InetSocketAddress(spec.local, 0))
                OpenLink(spec, s)
            } catch (_: Exception) { s?.close(); null }
        }
        val old = open
        open = kept + added
        old.filter { it !in kept }.forEach { it.socket.close() }
        if (linkCount != open.size) { linkCount = open.size; onPeersChanged() }
    }

    private fun helloLoop() {
        while (running) {
            refreshLinks()
            announceAll(Packet.HELLO)
            val cutoff = now() - helloMs * 4
            if (peerMap.values.removeAll { it.lastSeen < cutoff }) onPeersChanged()
            synchronized(wake) { if (running) wake.wait(helloMs) }
        }
        announceAll(Packet.BYE)
        rx?.close()
        open.forEach { it.socket.close() }
        open = emptyList()
    }

    private fun announceAll(type: Int) {
        val data = hello(type)
        for (l in open) send(l, l.spec.broadcast, data)
        // Some access points drop broadcasts, so known peers are also told directly.
        for (p in peerMap.values) sendTo(p.address, data)
    }

    private fun receiveLoop(s: DatagramSocket) {
        val buf = ByteArray(Packet.MAX_SIZE + 1)
        while (running) {
            val d = DatagramPacket(buf, buf.size)
            try { s.receive(d) } catch (_: Exception) {
                if (s.isClosed) return
                continue
            }
            val p = Packet.parse(buf, d.length) ?: continue
            if (p.senderId == id) continue
            handle(p, d.address)
        }
    }

    private fun handle(p: Packet, from: InetAddress) {
        when (p.type) {
            Packet.AUDIO -> if (p.channel == channel) onAudio(p)
            Packet.BYE -> if (peerMap.remove(p.senderId) != null) onPeersChanged()
            else -> {
                val old = peerMap[p.senderId]
                if (old == null && peerMap.size >= MAX_PEERS) return
                val new = Peer(p.senderId, p.name, p.channel, p.burst and FLAG_BRIDGE != 0, from, now())
                peerMap[p.senderId] = new
                if (old == null && p.type == Packet.HELLO) sendTo(from, hello(Packet.HELLO_REPLY))
                if (old == null || old.name != new.name || old.channel != new.channel ||
                    old.isBridge != new.isBridge
                ) onPeersChanged()
            }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    companion object {
        const val PORT = 47474
        private const val MAX_PEERS = 32
        private const val FLAG_BRIDGE = 1
    }
}
