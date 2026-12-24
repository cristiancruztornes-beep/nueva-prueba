package com.example.vpn

/**
 * Lightweight pure-Kotlin IPv4 / TCP / UDP header parser, builder, and RFC 1071 checksum engine
 * used by ToDusVpnService to bridge Android TUN IPv4 packets onto rtcvpn_server.py TCP streams.
 */
object IpPacketCodec {
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val FLAG_FIN = 0x01
    const val FLAG_SYN = 0x02
    const val FLAG_RST = 0x04
    const val FLAG_PSH = 0x08
    const val FLAG_ACK = 0x10

    data class Ipv4Header(
        val headerLength: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: Int,
        val dstIp: Int,
    )

    data class TcpSegment(
        val srcPort: Int,
        val dstPort: Int,
        val seq: Long,
        val ack: Long,
        val headerLength: Int,
        val flags: Int,
        val window: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    ) {
        val isSyn: Boolean get() = (flags and FLAG_SYN) != 0
        val isAck: Boolean get() = (flags and FLAG_ACK) != 0
        val isFin: Boolean get() = (flags and FLAG_FIN) != 0
        val isRst: Boolean get() = (flags and FLAG_RST) != 0
    }

    data class UdpPacket(
        val srcPort: Int,
        val dstPort: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    )

    fun parseIpv4Header(packet: ByteArray, length: Int = packet.size): Ipv4Header? {
        if (length < 20) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl) return null
        val totalLen = readU16(packet, 2).coerceAtMost(length)
        if (totalLen < ihl) return null
        val proto = packet[9].toInt() and 0xFF
        val srcIp = readI32(packet, 12)
        val dstIp = readI32(packet, 16)
        return Ipv4Header(
            headerLength = ihl,
            totalLength = totalLen,
            protocol = proto,
            srcIp = srcIp,
            dstIp = dstIp,
        )
    }

    fun parseTcpSegment(packet: ByteArray, ip: Ipv4Header): TcpSegment? {
        val off = ip.headerLength
        if (ip.totalLength < off + 20) return null
        val srcPort = readU16(packet, off)
        val dstPort = readU16(packet, off + 2)
        val seq = readU32(packet, off + 4)
        val ack = readU32(packet, off + 8)
        val dataOffset = ((packet[off + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffset < 20 || ip.totalLength < off + dataOffset) return null
        val flags = packet[off + 13].toInt() and 0x3F
        val window = readU16(packet, off + 14)
        val payloadOffset = off + dataOffset
        val payloadLength = (ip.totalLength - payloadOffset).coerceAtLeast(0)
        return TcpSegment(
            srcPort = srcPort,
            dstPort = dstPort,
            seq = seq,
            ack = ack,
            headerLength = dataOffset,
            flags = flags,
            window = window,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength,
        )
    }

    fun parseUdpPacket(packet: ByteArray, ip: Ipv4Header): UdpPacket? {
        val off = ip.headerLength
        if (ip.totalLength < off + 8) return null
        val srcPort = readU16(packet, off)
        val dstPort = readU16(packet, off + 2)
        val udpLen = readU16(packet, off + 4)
        val payloadLen = (udpLen - 8).coerceAtLeast(0).coerceAtMost(ip.totalLength - (off + 8))
        return UdpPacket(
            srcPort = srcPort,
            dstPort = dstPort,
            payloadOffset = off + 8,
            payloadLength = payloadLen,
        )
    }

    fun buildIpv4TcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray = ByteArray(0),
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size - payloadOffset,
        mssOption: Int? = null,
        ipId: Int = 0,
    ): ByteArray {
        val tcpHeaderLen = if (mssOption != null) 24 else 20
        val ipHeaderLen = 20
        val totalLen = ipHeaderLen + tcpHeaderLen + payloadLength
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45.toByte() // version 4, IHL 5
        out[1] = 0x00
        writeU16(out, 2, totalLen)
        writeU16(out, 4, ipId and 0xFFFF)
        writeU16(out, 6, 0x4000) // Don't fragment
        out[8] = 64.toByte() // TTL
        out[9] = PROTO_TCP.toByte()
        writeI32(out, 12, srcIp)
        writeI32(out, 16, dstIp)
        writeU16(out, 10, computeChecksum(out, 0, ipHeaderLen))

        // TCP header
        val t = ipHeaderLen
        writeU16(out, t, srcPort)
        writeU16(out, t + 2, dstPort)
        writeU32(out, t + 4, seq)
        writeU32(out, t + 8, ack)
        out[t + 12] = ((tcpHeaderLen / 4) shl 4).toByte()
        out[t + 13] = (flags and 0xFF).toByte()
        writeU16(out, t + 14, window and 0xFFFF)
        writeU16(out, t + 16, 0) // checksum placeholder
        writeU16(out, t + 18, 0) // urgent ptr

        if (mssOption != null) {
            out[t + 20] = 2 // kind: MSS
            out[t + 21] = 4 // length: 4
            writeU16(out, t + 22, mssOption)
        }

        if (payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, t + tcpHeaderLen, payloadLength)
        }

        val tcpChecksum = computeTransportChecksum(srcIp, dstIp, PROTO_TCP, out, t, tcpHeaderLen + payloadLength)
        writeU16(out, t + 16, tcpChecksum)
        return out
    }

    fun buildIpv4UdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
        ipId: Int = 0,
    ): ByteArray {
        val ipHeaderLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val out = ByteArray(totalLen)

        out[0] = 0x45.toByte()
        writeU16(out, 2, totalLen)
        writeU16(out, 4, ipId and 0xFFFF)
        writeU16(out, 6, 0x4000)
        out[8] = 64.toByte()
        out[9] = PROTO_UDP.toByte()
        writeI32(out, 12, srcIp)
        writeI32(out, 16, dstIp)
        writeU16(out, 10, computeChecksum(out, 0, ipHeaderLen))

        val u = ipHeaderLen
        writeU16(out, u, srcPort)
        writeU16(out, u + 2, dstPort)
        writeU16(out, u + 4, udpLen)
        writeU16(out, u + 6, 0)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, u + 8, payload.size)
        }
        val udpSum = computeTransportChecksum(srcIp, dstIp, PROTO_UDP, out, u, udpLen)
        writeU16(out, u + 6, if (udpSum == 0) 0xFFFF else udpSum)
        return out
    }

    fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += readU16(data, i).toLong()
            i += 2
        }
        if (i < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun computeTransportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        segment: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        var sum = 0L
        sum += ((srcIp ushr 16) and 0xFFFF).toLong()
        sum += (srcIp and 0xFFFF).toLong()
        sum += ((dstIp ushr 16) and 0xFFFF).toLong()
        sum += (dstIp and 0xFFFF).toLong()
        sum += (protocol and 0xFF).toLong()
        sum += (length and 0xFFFF).toLong()

        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += readU16(segment, i).toLong()
            i += 2
        }
        if (i < end) {
            sum += ((segment[i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun formatIpv4(ip: Int): String =
        "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

    fun readU16(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    fun readU32(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFFL) shl 24) or
            ((buf[off + 1].toLong() and 0xFFL) shl 16) or
            ((buf[off + 2].toLong() and 0xFFL) shl 8) or
            (buf[off + 3].toLong() and 0xFFL)

    fun readI32(buf: ByteArray, off: Int): Int = readU32(buf, off).toInt()

    fun writeU16(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 1] = (value and 0xFF).toByte()
    }

    fun writeU32(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }

    fun writeI32(buf: ByteArray, off: Int, value: Int) {
        writeU32(buf, off, value.toLong() and 0xFFFFFFFFL)
    }
}
