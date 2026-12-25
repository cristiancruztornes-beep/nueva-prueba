package com.example.vpn

import com.example.xproto.AcceptSignal
import com.example.xproto.TurnConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.io.ByteArrayOutputStream
import java.util.Base64

object TunnelFrameType {
    const val OPEN: Int = 0
    const val DATA: Int = 1
    const val CLOSE: Int = 2
    const val OPEN_ERROR: Int = 3
    const val OPEN_OK: Int = 4
    const val PING: Int = 5
    const val PONG: Int = 6
    const val HEADER_SIZE: Int = 7
    const val MAX_CHUNK: Int = 16384
    const val MAX_FRAME_PAYLOAD: Int = 65535
}

data class TunnelFrame(
    val type: Int,
    val sid: Long, // unsigned 32-bit stored in Long
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TunnelFrame) return false
        return type == other.type && sid == other.sid && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type
        result = 31 * result + sid.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/**
 * Exact Kotlin port of the rtcvpn_server.py binary DataChannel framing:
 *   [tipo 1B][sid 4B big-endian][len 2B big-endian][payload]
 */
object TunnelFrameCodec {

    fun encode(type: Int, sid: Long, payload: ByteArray = ByteArray(0)): ByteArray {
        val safeLen = payload.size.coerceAtMost(TunnelFrameType.MAX_FRAME_PAYLOAD)
        val out = ByteArray(TunnelFrameType.HEADER_SIZE + safeLen)
        out[0] = (type and 0xFF).toByte()
        out[1] = ((sid ushr 24) and 0xFF).toByte()
        out[2] = ((sid ushr 16) and 0xFF).toByte()
        out[3] = ((sid ushr 8) and 0xFF).toByte()
        out[4] = (sid and 0xFF).toByte()
        out[5] = ((safeLen ushr 8) and 0xFF).toByte()
        out[6] = (safeLen and 0xFF).toByte()
        if (safeLen > 0) {
            System.arraycopy(payload, 0, out, TunnelFrameType.HEADER_SIZE, safeLen)
        }
        return out
    }

    fun encodeOpen(sid: Long, hostPort: String): ByteArray =
        encode(TunnelFrameType.OPEN, sid, hostPort.toByteArray(Charsets.UTF_8))

    fun encodeClose(sid: Long): ByteArray =
        encode(TunnelFrameType.CLOSE, sid, ByteArray(0))

    fun encodePing(): ByteArray =
        encode(TunnelFrameType.PING, 0L, ByteArray(0))

    fun encodeDataChunks(
        sid: Long,
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size - offset,
        maxChunk: Int = TunnelFrameType.MAX_CHUNK,
    ): List<ByteArray> {
        if (length <= 0) return emptyList()
        val chunkLimit = maxChunk.coerceIn(512, TunnelFrameType.MAX_FRAME_PAYLOAD)
        val chunks = mutableListOf<ByteArray>()
        var pos = offset
        val end = offset + length
        while (pos < end) {
            val size = (end - pos).coerceAtMost(chunkLimit)
            val slice = data.copyOfRange(pos, pos + size)
            chunks.add(encode(TunnelFrameType.DATA, sid, slice))
            pos += size
        }
        return chunks
    }

    /**
     * Decodes one or more concatenated frames from a single DataChannel binary message.
     * Returns decoded frames and whether a trailing frame was truncated.
     */
    fun decodeAll(bytes: ByteArray): Pair<List<TunnelFrame>, Boolean> {
        val frames = mutableListOf<TunnelFrame>()
        var i = 0
        val n = bytes.size
        var truncated = false
        while (i + TunnelFrameType.HEADER_SIZE <= n) {
            val type = bytes[i].toInt() and 0xFF
            val sid = ((bytes[i + 1].toLong() and 0xFFL) shl 24) or
                ((bytes[i + 2].toLong() and 0xFFL) shl 16) or
                ((bytes[i + 3].toLong() and 0xFFL) shl 8) or
                (bytes[i + 4].toLong() and 0xFFL)
            val len = ((bytes[i + 5].toInt() and 0xFF) shl 8) or
                (bytes[i + 6].toInt() and 0xFF)
            val payloadStart = i + TunnelFrameType.HEADER_SIZE
            if (payloadStart + len > n) {
                truncated = true
                break
            }
            val payload = if (len > 0) bytes.copyOfRange(payloadStart, payloadStart + len) else ByteArray(0)
            frames.add(TunnelFrame(type = type, sid = sid, payload = payload))
            i = payloadStart + len
        }
        if (i < n && !truncated) {
            truncated = true
        }
        return frames to truncated
    }

    fun concatFrames(frames: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        frames.forEach { out.write(it) }
        return out.toByteArray()
    }
}

/**
 * Signaling parser & formatter matching rtcvpn_server.py exactly.
 */
object SignalingCodec {
    private val moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val queryContentRegex = Regex("<query\\b[^>]*>([^<]+)</query>", setOf(RegexOption.DOT_MATCHES_ALL))

    fun buildCallMessage(clientPhone: String): String = "CALL:$clientPhone"
    fun buildOfferMessage(offerSdp: String): String = "OFFER:$offerSdp"
    const val READY_MESSAGE = "READY"

    fun parseAccept(body: String): AcceptSignal? {
        if (!body.startsWith("ACCEPT:")) return null
        val json = body.removePrefix("ACCEPT:").trim()
        return try {
            val map = mapAdapter.fromJson(json) ?: return null
            val serverPhone = map["server_phone"]?.toString().orEmpty()
            val serverJid = map["server_jid"]?.toString().orEmpty()
            @Suppress("UNCHECKED_CAST")
            val turnMap = map["turn"] as? Map<String, Any?> ?: return null
            val turn = parseTurnMap(turnMap) ?: return null
            if (serverJid.isBlank()) return null
            AcceptSignal(
                serverPhone = serverPhone,
                serverJid = serverJid,
                turn = turn,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64TurnFromIq(xml: String): Pair<String, TurnConfig?>? {
        val b64 = queryContentRegex.find(xml)?.groupValues?.get(1)?.trim() ?: return null
        if (b64.isEmpty()) return null
        val decoded = try {
            String(Base64.getDecoder().decode(b64), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return decoded to parseTurnJson(decoded)
    }

    fun parseTurnJson(json: String): TurnConfig? {
        return try {
            val map = mapAdapter.fromJson(json.trim()) ?: return null
            parseTurnMap(map)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseTurnMap(map: Map<String, Any?>): TurnConfig? {
        val uris = mutableListOf<String>()
        val rawUris = map["uris"] as? List<*>
        rawUris?.forEach { entry ->
            val uri = when (entry) {
                is String -> entry
                is Map<*, *> -> entry["uri"]?.toString()
                else -> null
            }
            if (!uri.isNullOrBlank() && uri !in uris) {
                uris.add(uri)
            }
        }
        val username = map["username"]?.toString().orEmpty()
        val password = map["password"]?.toString().orEmpty()
        val ttl = when (val raw = map["ttl"]) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        if (uris.isEmpty() || username.isEmpty() || password.isEmpty()) {
            return null
        }
        return TurnConfig(
            uris = uris,
            username = username,
            password = password,
            ttl = ttl,
        )
    }

    private val relayCandidateRegex = Regex("\\btyp\\s+relay\\b")

    fun extractAnswerSdp(body: String): String? {
        if (!body.startsWith("ANSWER:")) return null
        return normalizeSdpLineEndings(body.removePrefix("ANSWER:"))
    }

    /**
     * Normalizes SDP line endings to RFC 4566 CRLF (\r\n), because XMPP XML transport
     * often strips \r into bare \n inside <b>...</b>.
     */
    fun normalizeSdpLineEndings(sdp: String): String {
        val normalized = sdp.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')
        return if (normalized.isEmpty()) "" else normalized.replace("\n", "\r\n") + "\r\n"
    }

    /**
     * Expands bare turn:/turns: URIs (as returned by todus:turn:cred, e.g. turn:152.207.206.92:3478)
     * to try both default UDP and ?transport=tcp so WebRTC ICE succeeds on mobile networks where
     * UDP TURN is blocked or dropped.
     */
    fun expandTurnUris(uris: List<String>): List<String> {
        val expanded = LinkedHashSet<String>()
        uris.forEach { raw ->
            val uri = raw.trim()
            if (uri.isEmpty()) return@forEach
            expanded.add(uri)
            val isTurn = uri.startsWith("turn:", ignoreCase = true) ||
                uri.startsWith("turns:", ignoreCase = true)
            if (isTurn) {
                if (!uri.contains("transport=", ignoreCase = true)) {
                    val sep = if ('?' in uri) "&" else "?"
                    expanded.add("${uri}${sep}transport=tcp")
                } else if (uri.contains("transport=udp", ignoreCase = true)) {
                    expanded.add(
                        uri.replace(Regex("transport=udp", RegexOption.IGNORE_CASE), "transport=tcp"),
                    )
                }
            }
        }
        return expanded.toList()
    }

    fun isRelayCandidate(candidateSdp: String): Boolean =
        relayCandidateRegex.containsMatchIn(candidateSdp)

    /**
     * Extracts all `a=candidate:` lines from an SDP.
     */
    fun extractCandidateLines(sdp: String): List<String> =
        sdp.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.startsWith("a=candidate:") }
            .toList()

    /**
     * Extracts key negotiation attributes (m=, c=, a=setup:, a=ice-options:, a=end-of-candidates)
     * for diagnostic logging without dumping crypto secrets.
     */
    fun extractSdpSummaryLines(sdp: String): List<String> =
        sdp.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { line ->
                line.startsWith("m=") ||
                    line.startsWith("c=") ||
                    line.startsWith("a=setup:") ||
                    line.startsWith("a=ice-options:") ||
                    line == "a=end-of-candidates" ||
                    line.startsWith("a=sctp-port:")
            }
            .toList()

    /**
     * Appends `a=end-of-candidates` to an already-gathered SDP if not already present,
     * signaling to non-trickle peers (such as aiortc/aioice) that no further candidates will follow.
     */
    fun appendEndOfCandidatesIfMissing(sdp: String): String {
        val normalized = normalizeSdpLineEndings(sdp)
        if (normalized.isEmpty()) return ""
        val lines = normalized.trimEnd('\r', '\n').split("\r\n")
        if (lines.any { it == "a=end-of-candidates" }) {
            return normalized
        }
        return (lines + "a=end-of-candidates").joinToString("\r\n") + "\r\n"
    }

    /**
     * Counts relay vs non-relay candidates in an SDP.
     */
    fun countSdpCandidates(sdp: String): Pair<Int, Int> {
        var relay = 0
        var other = 0
        sdp.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (line.startsWith("a=candidate:")) {
                if (isRelayCandidate(line)) relay++ else other++
            }
        }
        return relay to other
    }
}
