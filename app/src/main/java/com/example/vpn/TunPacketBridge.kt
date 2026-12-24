package com.example.vpn

import com.example.xproto.LogLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure-Kotlin userspace IPv4/TCP + DNS (UDP:53 -> TCP:53 RFC 1035) bridge
 * mapping TUN packets <-> rtcvpn_server.py binary DataChannel frames.
 */
class TunPacketBridge(
    private val maxChunkBytes: Int = TunnelFrameType.MAX_CHUNK,
    private val writeTunPacket: (ByteArray) -> Unit,
    private val sendFrameBytes: (ByteArray) -> Boolean,
    private val onLog: (LogLevel, String) -> Unit,
    private val onStatsChanged: (bytesTx: Long, bytesRx: Long, activeStreams: Int) -> Unit,
    private val onPongReceived: (rttMs: Long?) -> Unit,
) {
    private val nextSid = AtomicInteger(1)
    private val ipIdCounter = AtomicInteger(100)
    private val txBytes = AtomicLong(0L)
    private val rxBytes = AtomicLong(0L)
    private val lastPingSentMs = AtomicLong(0L)

    private val tcpSessionsByKey = ConcurrentHashMap<FlowKey, TcpSession>()
    private val tcpSessionsBySid = ConcurrentHashMap<Long, TcpSession>()
    private val dnsSessionsBySid = ConcurrentHashMap<Long, DnsSession>()
    private val probeSessions = ConcurrentHashMap<Long, ProbeSession>()

    private data class FlowKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int,
    )

    private enum class TcpState {
        CONNECTING,
        ESTABLISHED,
        CLOSED,
    }

    private class TcpSession(
        val sid: Long,
        val key: FlowKey,
        val serverSeqStart: Long,
        var clientNextSeq: Long,
        var serverNextSeq: Long,
        @Volatile var state: TcpState = TcpState.CONNECTING,
    )

    private class DnsSession(
        val sid: Long,
        val clientIp: Int,
        val clientPort: Int,
        val dnsIp: Int,
        val dnsPort: Int,
        val queryPayload: ByteArray,
        val readBuffer: ByteArrayOutputStream = ByteArrayOutputStream(),
    )

    private class ProbeSession(
        val sid: Long,
        val target: String,
        val openResult: CompletableDeferred<Result<Unit>> = CompletableDeferred(),
        val dataBuffer: ByteArrayOutputStream = ByteArrayOutputStream(),
        val done: CompletableDeferred<String> = CompletableDeferred(),
    )

    fun activeStreamCount(): Int = tcpSessionsBySid.size + dnsSessionsBySid.size

    fun currentTxBytes(): Long = txBytes.get()

    fun currentRxBytes(): Long = rxBytes.get()

    fun handleOutboundTunPacket(packet: ByteArray, length: Int) {
        val ip = IpPacketCodec.parseIpv4Header(packet, length) ?: return
        when (ip.protocol) {
            IpPacketCodec.PROTO_TCP -> {
                val tcp = IpPacketCodec.parseTcpSegment(packet, ip) ?: return
                handleOutboundTcp(ip, tcp, packet)
            }
            IpPacketCodec.PROTO_UDP -> {
                val udp = IpPacketCodec.parseUdpPacket(packet, ip) ?: return
                if (udp.dstPort == 53 && udp.payloadLength > 0) {
                    val query = packet.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength)
                    handleOutboundDns(ip, udp, query)
                }
            }
        }
    }

    private fun handleOutboundTcp(ip: IpPacketCodec.Ipv4Header, tcp: IpPacketCodec.TcpSegment, raw: ByteArray) {
        val key = FlowKey(ip.srcIp, tcp.srcPort, ip.dstIp, tcp.dstPort)
        val existing = tcpSessionsByKey[key]

        if (tcp.isRst) {
            if (existing != null) {
                closeTcpSession(existing, sendCloseToServer = true, sendRstToTun = false)
            }
            return
        }

        if (tcp.isSyn && !tcp.isAck) {
            if (existing != null) {
                if (existing.state == TcpState.ESTABLISHED) {
                    sendTcpControl(existing, IpPacketCodec.FLAG_SYN or IpPacketCodec.FLAG_ACK, mssOption = 1320)
                }
                return
            }
            val sid = allocateSid()
            val iss = 1000L + (sid * 17L)
            val session = TcpSession(
                sid = sid,
                key = key,
                serverSeqStart = iss,
                clientNextSeq = (tcp.seq + 1L) and 0xFFFFFFFFL,
                serverNextSeq = iss,
                state = TcpState.CONNECTING,
            )
            tcpSessionsByKey[key] = session
            tcpSessionsBySid[sid] = session
            emitStats()

            val target = "${IpPacketCodec.formatIpv4(ip.dstIp)}:${tcp.dstPort}"
            onLog(LogLevel.INFO, "[open] sid=$sid -> $target")
            transmitFrame(TunnelFrameCodec.encodeOpen(sid, target))
            return
        }

        val session = existing ?: return

        synchronized(session) {
            if (session.state == TcpState.CLOSED) return

            if (tcp.payloadLength > 0) {
                // Only forward in-order bytes to avoid corrupting the TCP byte stream over DataChannel
                val expected = session.clientNextSeq
                if (tcp.seq == expected) {
                    session.clientNextSeq = (tcp.seq + tcp.payloadLength.toLong()) and 0xFFFFFFFFL
                    val chunks = TunnelFrameCodec.encodeDataChunks(
                        sid = session.sid,
                        data = raw,
                        offset = tcp.payloadOffset,
                        length = tcp.payloadLength,
                        maxChunk = maxChunkBytes,
                    )
                    chunks.forEach { frame -> transmitFrame(frame) }
                    txBytes.addAndGet(tcp.payloadLength.toLong())
                    emitStats()
                    // ACK the received client payload immediately
                    sendTcpControl(session, IpPacketCodec.FLAG_ACK)
                } else {
                    // Duplicate or out-of-order segment -> re-ACK expected seq
                    sendTcpControl(session, IpPacketCodec.FLAG_ACK)
                }
            }

            if (tcp.isFin) {
                session.clientNextSeq = (session.clientNextSeq + 1L) and 0xFFFFFFFFL
                sendTcpControl(session, IpPacketCodec.FLAG_FIN or IpPacketCodec.FLAG_ACK)
                closeTcpSession(session, sendCloseToServer = true, sendRstToTun = false)
            }
        }
    }

    private fun handleOutboundDns(ip: IpPacketCodec.Ipv4Header, udp: IpPacketCodec.UdpPacket, query: ByteArray) {
        val sid = allocateSid()
        val dnsSession = DnsSession(
            sid = sid,
            clientIp = ip.srcIp,
            clientPort = udp.srcPort,
            dnsIp = ip.dstIp,
            dnsPort = udp.dstPort,
            queryPayload = query,
        )
        dnsSessionsBySid[sid] = dnsSession
        emitStats()
        val target = "${IpPacketCodec.formatIpv4(ip.dstIp)}:${udp.dstPort}"
        transmitFrame(TunnelFrameCodec.encodeOpen(sid, target))
    }

    fun handleIncomingDcMessage(bytes: ByteArray) {
        val (frames, truncated) = TunnelFrameCodec.decodeAll(bytes)
        if (truncated) {
            onLog(LogLevel.WARN, "[dc] frame truncado recibido (${bytes.size} bytes)")
        }
        frames.forEach { frame ->
            handleFrame(frame)
        }
    }

    private fun handleFrame(frame: TunnelFrame) {
        when (frame.type) {
            TunnelFrameType.OPEN_OK -> {
                tcpSessionsBySid[frame.sid]?.let { session ->
                    synchronized(session) {
                        session.state = TcpState.ESTABLISHED
                        sendTcpControl(session, IpPacketCodec.FLAG_SYN or IpPacketCodec.FLAG_ACK, mssOption = 1320)
                        session.serverNextSeq = (session.serverNextSeq + 1L) and 0xFFFFFFFFL
                    }
                    onLog(LogLevel.INFO, "[open] sid=${frame.sid} OPEN_OK")
                    return
                }
                dnsSessionsBySid[frame.sid]?.let { dns ->
                    // RFC 1035 DNS-over-TCP 2-byte big-endian length prefix
                    val len = dns.queryPayload.size
                    val framedQuery = ByteArray(2 + len)
                    framedQuery[0] = ((len ushr 8) and 0xFF).toByte()
                    framedQuery[1] = (len and 0xFF).toByte()
                    System.arraycopy(dns.queryPayload, 0, framedQuery, 2, len)
                    transmitFrame(TunnelFrameCodec.encode(TunnelFrameType.DATA, dns.sid, framedQuery))
                    txBytes.addAndGet(framedQuery.size.toLong())
                    emitStats()
                    return
                }
                probeSessions[frame.sid]?.openResult?.complete(Result.success(Unit))
            }

            TunnelFrameType.OPEN_ERROR -> {
                val msg = if (frame.payload.size > 1) {
                    val code = frame.payload[0].toInt() and 0xFF
                    "code=$code ${String(frame.payload, 1, frame.payload.size - 1, Charsets.UTF_8)}"
                } else {
                    "error"
                }
                onLog(LogLevel.WARN, "[open] sid=${frame.sid} ERROR $msg")
                tcpSessionsBySid[frame.sid]?.let { session ->
                    closeTcpSession(session, sendCloseToServer = false, sendRstToTun = true)
                    return
                }
                dnsSessionsBySid.remove(frame.sid)?.let {
                    emitStats()
                    return
                }
                probeSessions[frame.sid]?.openResult?.complete(Result.failure(IllegalStateException(msg)))
            }

            TunnelFrameType.DATA -> {
                if (frame.payload.isEmpty()) return
                rxBytes.addAndGet(frame.payload.size.toLong())
                emitStats()

                tcpSessionsBySid[frame.sid]?.let { session ->
                    synchronized(session) {
                        if (session.state != TcpState.ESTABLISHED) return
                        var pos = 0
                        val total = frame.payload.size
                        while (pos < total) {
                            val sliceLen = (total - pos).coerceAtMost(1300)
                            val pkt = IpPacketCodec.buildIpv4TcpPacket(
                                srcIp = session.key.dstIp,
                                dstIp = session.key.srcIp,
                                srcPort = session.key.dstPort,
                                dstPort = session.key.srcPort,
                                seq = session.serverNextSeq,
                                ack = session.clientNextSeq,
                                flags = IpPacketCodec.FLAG_PSH or IpPacketCodec.FLAG_ACK,
                                payload = frame.payload,
                                payloadOffset = pos,
                                payloadLength = sliceLen,
                                ipId = ipIdCounter.getAndIncrement(),
                            )
                            writeTunPacket(pkt)
                            session.serverNextSeq = (session.serverNextSeq + sliceLen.toLong()) and 0xFFFFFFFFL
                            pos += sliceLen
                        }
                    }
                    return
                }

                dnsSessionsBySid[frame.sid]?.let { dns ->
                    synchronized(dns) {
                        dns.readBuffer.write(frame.payload)
                        val acc = dns.readBuffer.toByteArray()
                        if (acc.size >= 2) {
                            val expectedLen = ((acc[0].toInt() and 0xFF) shl 8) or (acc[1].toInt() and 0xFF)
                            if (acc.size >= 2 + expectedLen) {
                                val dnsBody = acc.copyOfRange(2, 2 + expectedLen)
                                val udpPkt = IpPacketCodec.buildIpv4UdpPacket(
                                    srcIp = dns.dnsIp,
                                    dstIp = dns.clientIp,
                                    srcPort = dns.dnsPort,
                                    dstPort = dns.clientPort,
                                    payload = dnsBody,
                                    ipId = ipIdCounter.getAndIncrement(),
                                )
                                writeTunPacket(udpPkt)
                                dnsSessionsBySid.remove(dns.sid)
                                emitStats()
                                transmitFrame(TunnelFrameCodec.encodeClose(dns.sid))
                            }
                        }
                    }
                    return
                }

                probeSessions[frame.sid]?.let { probe ->
                    synchronized(probe) {
                        if (probe.dataBuffer.size() < 8192) {
                            val allow = (8192 - probe.dataBuffer.size()).coerceAtMost(frame.payload.size)
                            probe.dataBuffer.write(frame.payload, 0, allow)
                        }
                    }
                }
            }

            TunnelFrameType.CLOSE -> {
                tcpSessionsBySid[frame.sid]?.let { session ->
                    synchronized(session) {
                        if (session.state == TcpState.ESTABLISHED) {
                            sendTcpControl(session, IpPacketCodec.FLAG_FIN or IpPacketCodec.FLAG_ACK)
                        }
                    }
                    closeTcpSession(session, sendCloseToServer = false, sendRstToTun = false)
                    return
                }
                dnsSessionsBySid.remove(frame.sid)?.let {
                    emitStats()
                    return
                }
                probeSessions.remove(frame.sid)?.let { probe ->
                    probe.done.complete(probe.dataBuffer.toString(Charsets.UTF_8.name()))
                }
            }

            TunnelFrameType.PONG -> {
                val sent = lastPingSentMs.getAndSet(0L)
                val rtt = if (sent > 0L) (System.currentTimeMillis() - sent).coerceAtLeast(1L) else null
                onLog(LogLevel.RX, "[dc] PONG recibido${if (rtt != null) " (${rtt} ms)" else ""}")
                onPongReceived(rtt)
            }

            else -> Unit
        }
    }

    fun sendPing(): Boolean {
        lastPingSentMs.set(System.currentTimeMillis())
        return transmitFrame(TunnelFrameCodec.encodePing())
    }

    suspend fun probeTcp(targetHostPort: String): Result<String> {
        val clean = targetHostPort.trim()
        val colonIdx = clean.lastIndexOf(':')
        if (colonIdx <= 0 || colonIdx >= clean.lastIndex) {
            return Result.failure(IllegalArgumentException("Usa formato host:puerto (ej. api.ipify.org:80)"))
        }
        val host = clean.substring(0, colonIdx).trim('[', ']')
        val port = clean.substring(colonIdx + 1).toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Puerto inválido"))

        val sid = allocateSid()
        val session = ProbeSession(sid = sid, target = "$host:$port")
        probeSessions[sid] = session
        try {
            if (!transmitFrame(TunnelFrameCodec.encodeOpen(sid, "$host:$port"))) {
                return Result.failure(IllegalStateException("DataChannel no abierto"))
            }
            val opened = withTimeoutOrNull(12_000L) { session.openResult.await() }
                ?: return Result.failure(IllegalStateException("Timeout esperando OPEN_OK"))
            opened.getOrElse { return Result.failure(it) }

            // If HTTP port 80, issue a minimal GET request so the user immediately sees their exit IP
            if (port == 80) {
                val req = "GET / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\nUser-Agent: XProto/1.0\r\n\r\n"
                    .toByteArray(Charsets.UTF_8)
                transmitFrame(TunnelFrameCodec.encode(TunnelFrameType.DATA, sid, req))
                val resp = withTimeoutOrNull(10_000L) { session.done.await() }
                    ?: synchronized(session) { session.dataBuffer.toString(Charsets.UTF_8.name()) }
                val summary = resp.substringAfter("\r\n\r\n", resp).trim().take(300)
                return Result.success("OPEN_OK ($host:$port)\n${summary.ifEmpty { resp.take(200) }}")
            }

            transmitFrame(TunnelFrameCodec.encodeClose(sid))
            return Result.success("OPEN_OK: conexión TCP establecida a $host:$port por el túnel.")
        } finally {
            probeSessions.remove(sid)
        }
    }

    fun closeAll() {
        tcpSessionsBySid.values.toList().forEach {
            closeTcpSession(it, sendCloseToServer = true, sendRstToTun = false)
        }
        dnsSessionsBySid.keys.toList().forEach { sid ->
            transmitFrame(TunnelFrameCodec.encodeClose(sid))
        }
        dnsSessionsBySid.clear()
        probeSessions.values.forEach {
            it.openResult.complete(Result.failure(IllegalStateException("Túnel cerrado")))
            it.done.complete("")
        }
        probeSessions.clear()
        emitStats()
    }

    private fun closeTcpSession(session: TcpSession, sendCloseToServer: Boolean, sendRstToTun: Boolean) {
        synchronized(session) {
            if (session.state == TcpState.CLOSED) return
            session.state = TcpState.CLOSED
            if (sendRstToTun) {
                sendTcpControl(session, IpPacketCodec.FLAG_RST or IpPacketCodec.FLAG_ACK)
            }
        }
        tcpSessionsByKey.remove(session.key)
        tcpSessionsBySid.remove(session.sid)
        if (sendCloseToServer) {
            transmitFrame(TunnelFrameCodec.encodeClose(session.sid))
        }
        emitStats()
    }

    private fun sendTcpControl(session: TcpSession, flags: Int, mssOption: Int? = null) {
        val pkt = IpPacketCodec.buildIpv4TcpPacket(
            srcIp = session.key.dstIp,
            dstIp = session.key.srcIp,
            srcPort = session.key.dstPort,
            dstPort = session.key.srcPort,
            seq = session.serverNextSeq,
            ack = session.clientNextSeq,
            flags = flags,
            mssOption = mssOption,
            ipId = ipIdCounter.getAndIncrement(),
        )
        writeTunPacket(pkt)
    }

    private fun transmitFrame(bytes: ByteArray): Boolean = sendFrameBytes(bytes)

    private fun allocateSid(): Long = nextSid.getAndIncrement().toLong() and 0x7FFFFFFFL

    private fun emitStats() {
        onStatsChanged(txBytes.get(), rxBytes.get(), activeStreamCount())
    }
}
