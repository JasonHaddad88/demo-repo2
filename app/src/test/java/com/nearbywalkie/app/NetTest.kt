package com.nearbywalkie.app

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** Runs whole nodes against each other over real sockets on separate loopback addresses. */
class NetTest {
    private val nodes = ArrayList<NetNode>()
    private fun addr(n: Int) = InetAddress.getByName("127.0.0.$n") as Inet4Address

    private fun node(at: Int, announcesTo: Int, heard: MutableList<Packet> = ArrayList()): NetNode {
        // "Broadcast" goes to a single address, as loopback has no real broadcast.
        val link = LinkSpec(addr(at), 24, addr(announcesTo))
        return NetNode(at.toLong(), { listOf(link) }, { heard += it }, {},
            InetSocketAddress(addr(at), NetNode.PORT), helloMs = 100
        ).also { it.name = "n$at"; nodes += it; it.start() }
    }

    private fun waitFor(what: String, test: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!test()) { if (System.nanoTime() > end) fail("timed out: $what"); Thread.sleep(10) }
    }

    @After fun close() { nodes.forEach { it.stop() }; Thread.sleep(200) }

    @Test fun phonesFindEachOtherAndTalk() {
        val heard = CopyOnWriteArrayList<Packet>()
        val a = node(11, 12)
        // b never reaches a by broadcast, only by replying.
        val b = node(12, 99, heard)
        waitFor("discovery") { a.peers.size == 1 && b.peers.size == 1 }
        assertEquals("n12", a.peers[0].name)

        val v = VoiceSender(a::sendAudio)
        repeat(20) { v.frame(tone(it)) }
        v.end()
        waitFor("voice") { heard.size == 23 }
        assertEquals((0 until 20).toList(), heard.take(20).map { it.seq })
        assertTrue(heard.last().body.isEmpty())

        val r = Receiver(b::nameOf)
        heard.forEach { r.offer(it) }
        assertEquals(listOf("n11"), r.talkers)
        assertTrue(Vox.rms(r.mix()!!) > 3000)
    }

    @Test fun otherChannelsHearNothing() {
        val heard = CopyOnWriteArrayList<Packet>()
        val a = node(21, 22)
        val b = node(22, 21, heard)
        b.channel = 5
        waitFor("channel change") { a.peers.any { it.channel == 5 } }
        VoiceSender(a::sendAudio).frame(tone(0))
        Thread.sleep(200)
        assertTrue(heard.isEmpty())
    }

    @Test fun leavingRemovesPeer() {
        val a = node(31, 32)
        val b = node(32, 31)
        waitFor("discovery") { a.peers.size == 1 && b.peers.size == 1 }
        b.stop()
        waitFor("goodbye") { a.peers.isEmpty() }
    }

    @Test fun garbageIsRejected() {
        val rnd = Random(1)
        repeat(20_000) {
            val d = rnd.nextBytes(rnd.nextInt(0, 600))
            assertNull(Packet.parse(d, d.size))
        }
        val good = Packet(Packet.HELLO, 3, 9, body = Packet.nameBytes("Zoë")).toBytes()
        assertEquals("Zoë", Packet.parse(good, good.size)!!.name)
        assertNull(Packet.parse(good.copyOf().also { it[5] = 99 }, good.size))
        // Right header, random remainder: must never throw.
        repeat(20_000) {
            val d = good.copyOf(22) + rnd.nextBytes(rnd.nextInt(0, 400))
            for (i in 4 until 22) d[i] = rnd.nextInt().toByte()
            Packet.parse(d, d.size)?.let { p -> p.name; Adpcm.decode(p.body, Audio.FRAME) }
        }
    }

    @Test fun longNamesAreCutOnCharacterBoundary() {
        val b = Packet.nameBytes("😀".repeat(30))
        assertEquals(64, b.size)
        assertEquals("😀".repeat(16), String(b))
    }

    @Test fun subnetMaths() {
        val a = InetAddress.getByName("192.168.43.1") as Inet4Address
        assertEquals("192.168.43.255", LinkSpec.broadcastOf(a, 24).hostAddress)
        assertEquals("192.168.47.255", LinkSpec.broadcastOf(a, 21).hostAddress)
        val l = LinkSpec(a, 24, LinkSpec.broadcastOf(a, 24))
        assertTrue(l.contains(InetAddress.getByName("192.168.43.200")))
        assertFalse(l.contains(InetAddress.getByName("192.168.44.1")))
    }
}
