package com.example.vpn

import com.example.xproto.XProtoCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class TunnelProtocolTest {

    @Test
    fun frameCodec_roundTripsMultipleConcatenatedFrames() {
        val f1 = TunnelFrameCodec.encodeOpen(1L, "api.ipify.org:80")
        val f2 = TunnelFrameCodec.encode(TunnelFrameType.DATA, 42L, "hello".toByteArray(Charsets.UTF_8))
        val f3 = TunnelFrameCodec.encodePing()
        val f4 = TunnelFrameCodec.encodeClose(0xFFFFFFFFL)

        val combined = TunnelFrameCodec.concatFrames(listOf(f1, f2, f3, f4))
        val (decoded, truncated) = TunnelFrameCodec.decodeAll(combined)

        assertFalse(truncated)
        assertEquals(4, decoded.size)
        assertEquals(TunnelFrameType.OPEN, decoded[0].type)
        assertEquals(1L, decoded[0].sid)
        assertEquals("api.ipify.org:80", String(decoded[0].payload, Charsets.UTF_8))

        assertEquals(TunnelFrameType.DATA, decoded[1].type)
        assertEquals(42L, decoded[1].sid)
        assertEquals("hello", String(decoded[1].payload, Charsets.UTF_8))

        assertEquals(TunnelFrameType.PING, decoded[2].type)
        assertEquals(0L, decoded[2].sid)

        assertEquals(TunnelFrameType.CLOSE, decoded[3].type)
        assertEquals(0xFFFFFFFFL, decoded[3].sid)
    }

    @Test
    fun frameCodec_detectsTruncatedFrame() {
        val full = TunnelFrameCodec.encodeOpen(7L, "example.com:443")
        val partial = full.copyOfRange(0, full.size - 3)
        val (decoded, truncated) = TunnelFrameCodec.decodeAll(partial)
        assertTrue(decoded.isEmpty())
        assertTrue(truncated)
    }

    @Test
    fun frameCodec_chunksDataAtMaxChunk() {
        val payload = ByteArray(40_000) { (it % 251).toByte() }
        val encoded = TunnelFrameCodec.encodeDataChunks(sid = 9L, data = payload, maxChunk = 16_384)
        assertEquals(3, encoded.size)

        val combined = TunnelFrameCodec.concatFrames(encoded)
        val (decoded, truncated) = TunnelFrameCodec.decodeAll(combined)
        assertFalse(truncated)
        assertEquals(3, decoded.size)
        val reassembled = decoded.fold(ByteArray(0)) { acc, f -> acc + f.payload }
        assertArrayEquals(payload, reassembled)
    }

    @Test
    fun signalingCodec_parsesAcceptAndBase64Turn() {
        val acceptBody = """ACCEPT:{"server_phone":"5351112233","server_jid":"5351112233@im.todus.cu/abc_Server","turn":{"uris":["turn:152.207.206.92:3478"],"username":"u1","password":"p1"}}"""
        val accept = SignalingCodec.parseAccept(acceptBody)
        assertNotNull(accept)
        assertEquals("5351112233", accept!!.serverPhone)
        assertEquals("5351112233@im.todus.cu/abc_Server", accept.serverJid)
        assertEquals(listOf("turn:152.207.206.92:3478"), accept.turn.uris)
        assertEquals("u1", accept.turn.username)
        assertEquals("p1", accept.turn.password)

        val turnJson = """{"uris":[{"uri":"turn:152.207.206.92:3478"},{"uri":"turn:152.207.206.92:3478"}],"username":"usr","password":"pwd","ttl":3600}"""
        val b64 = Base64.getEncoder().encodeToString(turnJson.toByteArray(Charsets.UTF_8))
        val iqXml = "<iq i='r1' t='result'><query xmlns='todus:turn:cred'>$b64</query></iq>"
        val parsed = XProtoCodec.parseTurnCredentials(iqXml)
        assertNotNull(parsed.parsedTurn)
        assertEquals(listOf("turn:152.207.206.92:3478"), parsed.parsedTurn!!.uris)
        assertEquals("usr", parsed.parsedTurn!!.username)
        assertEquals(3600, parsed.parsedTurn!!.ttl)
    }

    @Test
    fun normalizeTodusPhone_prefixesCubanEightDigitNumbers() {
        assertEquals("5351234567", XProtoCodec.normalizeTodusPhone("51234567"))
        assertEquals("5351234567", XProtoCodec.normalizeTodusPhone("535 123-4567"))
        assertEquals("5351234567", XProtoCodec.normalizeTodusPhone("+53 51234567"))
    }

    @Test
    fun ipPacketCodec_buildsValidIpv4TcpAndUdpPackets() {
        val srcIp = (10 shl 24) or (8 shl 16) or 2
        val dstIp = (152 shl 24) or (207 shl 16) or (206 shl 8) or 92
        val payload = "GET / HTTP/1.1\r\n\r\n".toByteArray(Charsets.UTF_8)

        val tcpPkt = IpPacketCodec.buildIpv4TcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 80,
            seq = 100L,
            ack = 200L,
            flags = IpPacketCodec.FLAG_PSH or IpPacketCodec.FLAG_ACK,
            payload = payload,
            mssOption = 1320,
        )
        // IPv4 header checksum validates to 0
        assertEquals(0, IpPacketCodec.computeChecksum(tcpPkt, 0, 20))
        val ip = IpPacketCodec.parseIpv4Header(tcpPkt)
        assertNotNull(ip)
        assertEquals(IpPacketCodec.PROTO_TCP, ip!!.protocol)
        val tcp = IpPacketCodec.parseTcpSegment(tcpPkt, ip)
        assertNotNull(tcp)
        assertEquals(54321, tcp!!.srcPort)
        assertEquals(80, tcp.dstPort)
        assertEquals(payload.size, tcp.payloadLength)
        assertEquals("10.8.0.2", IpPacketCodec.formatIpv4(ip.srcIp))

        val udpPkt = IpPacketCodec.buildIpv4UdpPacket(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = 53,
            dstPort = 44444,
            payload = byteArrayOf(0x01, 0x02, 0x03, 0x04),
        )
        assertEquals(0, IpPacketCodec.computeChecksum(udpPkt, 0, 20))
        val udpIp = IpPacketCodec.parseIpv4Header(udpPkt)!!
        val udp = IpPacketCodec.parseUdpPacket(udpPkt, udpIp)!!
        assertEquals(53, udp.srcPort)
        assertEquals(44444, udp.dstPort)
        assertEquals(4, udp.payloadLength)
    }

    @Test
    fun signalingCodec_expandsTurnUrisForUdpAndTcp() {
        val expanded = SignalingCodec.expandTurnUris(listOf("turn:152.207.206.92:3478"))
        assertEquals(
            listOf(
                "turn:152.207.206.92:3478",
                "turn:152.207.206.92:3478?transport=tcp",
            ),
            expanded,
        )

        val udpExplicit = SignalingCodec.expandTurnUris(
            listOf("turn:152.207.206.92:3478?transport=udp", "turn:152.207.206.92:3478?transport=tcp"),
        )
        assertEquals(
            listOf(
                "turn:152.207.206.92:3478?transport=udp",
                "turn:152.207.206.92:3478?transport=tcp",
            ),
            udpExplicit,
        )
    }

    @Test
    fun signalingCodec_normalizesAnswerSdpCrlfAndCountsRelayCandidates() {
        val lfAnswer = "ANSWER:v=0\no=- 1 2 IN IP4 127.0.0.1\ns=-\nt=0 0\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\na=candidate:1 1 udp 16777215 152.207.206.92 50000 typ relay raddr 0.0.0.0 rport 0\na=candidate:2 1 udp 2122260223 192.168.1.10 51000 typ host"
        val sdp = SignalingCodec.extractAnswerSdp(lfAnswer)
        assertNotNull(sdp)
        assertTrue(sdp!!.endsWith("\r\n"))
        assertFalse(sdp.replace("\r\n", "").contains("\n"))

        val (relay, other) = SignalingCodec.countSdpCandidates(sdp)
        assertEquals(1, relay)
        assertEquals(1, other)
    }

    @Test
    fun signalingCodec_appendsEndOfCandidatesIdempotently() {
        val offerNoEnd = "v=0\no=- 1 2 IN IP4 127.0.0.1\ns=-\nt=0 0\na=candidate:1 1 udp 16860526 152.207.206.92 40000 typ relay"
        val withEnd = SignalingCodec.appendEndOfCandidatesIfMissing(offerNoEnd)
        assertTrue(withEnd.endsWith("a=end-of-candidates\r\n"))
        assertEquals(1, SignalingCodec.extractCandidateLines(withEnd).size)
        // Idempotent when called again
        assertEquals(withEnd, SignalingCodec.appendEndOfCandidatesIfMissing(withEnd))
    }
}
