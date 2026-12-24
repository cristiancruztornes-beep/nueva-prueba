package com.example.xproto

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object XProtoCodec {
    private const val ALPHA = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private val secureRandom = SecureRandom()
    private val jwtRegex = Regex("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")
    private val stanzaStartRegex = Regex("<(m|iq|presence)\\b")
    private val bodyTagRegex = Regex("<b\\b[^>]*>(.*?)</b>", setOf(RegexOption.DOT_MATCHES_ALL))
    private val fromAttrRegex = Regex("\\bf=['\"]([^'\"]+)['\"]")
    private val toAttrRegex = Regex("\\bo=['\"]([^'\"]+)['\"]")
    private val idAttrRegex = Regex("\\bi=['\"]([^'\"]+)['\"]")
    private val xmlAttrPairRegex = Regex("([a-zA-Z_:][a-zA-Z0-9_.:-]*)\\s*=\\s*['\"]([^'\"]*)['\"]")
    private val xmlLeafTagRegex = Regex("<([a-zA-Z_:][a-zA-Z0-9_.:-]*)\\b[^>]*>([^<]+)</\\1>")

    /**
     * Exact Kotlin port of `pb_field(num, data)` from xproto.py:
     * length-delimited protobuf field (wire type 2).
     */
    fun pbField(num: Int, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((num shl 3) or 2)
        var n = data.size
        while (n > 127) {
            out.write((n and 0x7F) or 0x80)
            n = n ushr 7
        }
        out.write(n)
        out.write(data)
        return out.toByteArray()
    }

    /**
     * Builds the binary protobuf request body: pb_field(1, phone) + pb_field(2, secret).
     */
    fun buildAuthBody(phone: String, secret: String): ByteArray {
        val p = pbField(1, phone.toByteArray(Charsets.UTF_8))
        val s = pbField(2, secret.toByteArray(Charsets.UTF_8))
        return p + s
    }

    fun toHex(bytes: ByteArray, spaced: Boolean = true): String {
        val sep = if (spaced) " " else ""
        return bytes.joinToString(sep) { "%02X".format(it) }
    }

    fun extractJwt(bytes: ByteArray): String? {
        val text = bytes.toString(Charsets.ISO_8859_1)
        return jwtRegex.find(text)?.value
    }

    fun decodeJwtInfo(jwt: String): JwtInfo? {
        val parts = jwt.trim().split(".")
        if (parts.size < 2) return null
        return try {
            val header = decodeBase64Url(parts[0])
            val payload = decodeBase64Url(parts[1])
            JwtInfo(
                raw = jwt.trim(),
                headerJson = header,
                payloadJson = payload,
                length = jwt.trim().length,
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun decodeBase64Url(segment: String): String {
        val padded = when (segment.length % 4) {
            2 -> "$segment=="
            3 -> "$segment="
            else -> segment
        }
        val bytes = Base64.getUrlDecoder().decode(padded)
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * Exact Kotlin port of `xml_escape(s)` from xproto.py.
     */
    fun xmlEscape(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("'", "&apos;")
            .replace("\"", "&quot;")

    /**
     * Exact Kotlin port of `xml_unescape(s)` from xproto.py.
     */
    fun xmlUnescape(s: String): String =
        s.replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun normalizeTodusPhone(raw: String): String {
        val digits = raw.filter(Char::isDigit)
        return when {
            digits.length == 8 && digits.startsWith("5") -> "53$digits"
            else -> digits
        }
    }

    fun randomSecret(length: Int = 32): String = randomId(length)

    fun computeResource(phone: String, suffix: String): String {
        if (phone.isBlank()) return suffix
        return md5Hex(phone) + suffix
    }

    fun computeFullJid(phone: String, host: String, suffix: String): String {
        val safePhone = phone.ifBlank { "5350000000" }
        val safeHost = host.ifBlank { XProtoDefaults.HOST }
        return "$safePhone@$safeHost/${computeResource(safePhone, suffix)}"
    }

    fun randomId(length: Int = 12): String =
        buildString(length) {
            repeat(length) {
                append(ALPHA[secureRandom.nextInt(ALPHA.length)])
            }
        }

    fun buildSaslPlainBase64(phone: String, jwt: String): String {
        val raw = "\u0000$phone\u0000$jwt".toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(raw)
    }

    /**
     * Exact Kotlin port of `TodusXmpp.body_of(elem)`.
     */
    fun bodyOf(elem: String): String? {
        val match = bodyTagRegex.find(elem) ?: return null
        return xmlUnescape(match.groupValues[1])
    }

    fun extractStanzaId(elem: String): String? = idAttrRegex.find(elem)?.groupValues?.get(1)

    fun extractSenderJid(elem: String): String =
        fromAttrRegex.find(elem)?.groupValues?.get(1)
            ?: toAttrRegex.find(elem)?.groupValues?.get(1)
            ?: ""

    fun buildMessageStanza(toJid: String, body: String, id: String = randomId(16)): String =
        "<m o='${xmlEscape(toJid)}' t='c' i='$id' xmlns='jc'><k xmlns='x8'/><b>${xmlEscape(body)}</b></m>"

    fun buildIqStanza(id: String, type: String, to: String?, payload: String): String {
        val toAttr = if (!to.isNullOrBlank()) " to='${xmlEscape(to.trim())}'" else ""
        return "<iq i='$id' t='${xmlEscape(type)}'$toAttr>$payload</iq>"
    }

    fun buildBindStanza(resource: String, id: String = randomId(12)): String =
        "<iq i='$id' t='set'><b1 xmlns='x4'><re>${xmlEscape(resource)}</re></b1></iq>"

    fun buildOpenStream(host: String): String =
        "<stream:stream xmlns='jc' o='${xmlEscape(host)}' xmlns:stream='x1' v='1.0'>"

    fun buildAuthStanza(phone: String, jwt: String): String =
        "<ah xmlns='ah:ns' e='PLAIN'>${buildSaslPlainBase64(phone, jwt)}</ah>"

    /**
     * Decodes Base64 JSON inside <query>...</query> (matching rtcvpn_server.py) and
     * also extracts fallback XML attributes & leaf tags while preserving raw XML.
     */
    fun parseTurnCredentials(xml: String): TurnCredentials {
        val fields = mutableListOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()

        val decoded = com.example.vpn.SignalingCodec.decodeBase64TurnFromIq(xml)
        val decodedJson = decoded?.first
        val parsedTurn = decoded?.second

        if (parsedTurn != null) {
            parsedTurn.uris.forEachIndexed { idx, uri ->
                fields.add("uri[$idx]" to uri)
            }
            fields.add("username" to parsedTurn.username)
            fields.add("password" to parsedTurn.password)
            parsedTurn.ttl?.let { fields.add("ttl" to "${it}s") }
        } else {
            xmlAttrPairRegex.findAll(xml).forEach { m ->
                val key = m.groupValues[1]
                val value = xmlUnescape(m.groupValues[2])
                if (key !in setOf("xmlns", "i") && value.isNotBlank()) {
                    val entryKey = "@$key=$value"
                    if (seen.add(entryKey)) {
                        fields.add(key to value)
                    }
                }
            }

            xmlLeafTagRegex.findAll(xml).forEach { m ->
                val tag = m.groupValues[1]
                val value = xmlUnescape(m.groupValues[2]).trim()
                if (value.isNotBlank()) {
                    val entryKey = "<$tag>=$value"
                    if (seen.add(entryKey)) {
                        fields.add(tag to value)
                    }
                }
            }
        }

        return TurnCredentials(
            rawXml = xml,
            fields = fields,
            decodedJson = decodedJson,
            parsedTurn = parsedTurn,
        )
    }

    /**
     * Streaming XML stanza extractor mirroring `TodusXmpp._drain()` from xproto.py.
     */
    class StanzaExtractor(private val maxBufferSize: Int = 200_000) {
        private val buffer = StringBuilder()

        fun feed(chunk: String): List<Pair<StanzaKind, String>> {
            if (chunk.isEmpty()) return emptyList()
            buffer.append(chunk)
            val results = mutableListOf<Pair<StanzaKind, String>>()

            while (true) {
                val current = buffer.toString()
                val match = stanzaStartRegex.find(current)
                if (match == null) {
                    if (buffer.length > maxBufferSize) {
                        buffer.clear()
                    }
                    break
                }
                if (match.range.first > 0) {
                    buffer.delete(0, match.range.first)
                }
                val b = buffer.toString()
                val tag = match.groupValues[1]
                val kind = when (tag) {
                    "iq" -> StanzaKind.IQ
                    "m" -> StanzaKind.MESSAGE
                    else -> StanzaKind.PRESENCE
                }
                val endGt = b.indexOf('>')
                if (endGt < 0) break

                val head = b.substring(0, endGt + 1)
                if (tag == "presence" || head.endsWith("/>")) {
                    results.add(kind to head)
                    buffer.delete(0, endGt + 1)
                    continue
                }
                val closeTag = "</$tag>"
                val closeIdx = b.indexOf(closeTag)
                if (closeIdx < 0) break
                val elem = b.substring(0, closeIdx + closeTag.length)
                results.add(kind to elem)
                buffer.delete(0, closeIdx + closeTag.length)
            }

            return results
        }

        fun clear() {
            buffer.clear()
        }
    }
}
