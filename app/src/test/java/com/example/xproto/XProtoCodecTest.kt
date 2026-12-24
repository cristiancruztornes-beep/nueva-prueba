package com.example.xproto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XProtoCodecTest {

    @Test
    fun pbField_encodesShortAndMultiByteVarint() {
        val shortField = XProtoCodec.pbField(1, "abc".toByteArray(Charsets.UTF_8))
        assertArrayEquals(byteArrayOf(0x0A, 0x03, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte()), shortField)

        val longPayload = ByteArray(130) { 0x41 }
        val longField = XProtoCodec.pbField(2, longPayload)
        // field 2 wire type 2 => (2<<3)|2 = 0x12; 130 => 0x82, 0x01
        assertEquals(0x12.toByte(), longField[0])
        assertEquals(0x82.toByte(), longField[1])
        assertEquals(0x01.toByte(), longField[2])
        assertEquals(133, longField.size)
    }

    @Test
    fun xmlEscapeAndUnescape_roundTrip() {
        val raw = "Hola <mundo> & 'toDus' \"test\""
        val escaped = XProtoCodec.xmlEscape(raw)
        assertEquals("Hola &lt;mundo&gt; &amp; &apos;toDus&apos; &quot;test&quot;", escaped)
        assertEquals(raw, XProtoCodec.xmlUnescape(escaped))
    }

    @Test
    fun bodyOf_extractsUnescapedBody() {
        val xml = "<m o='a@im.todus.cu' f='b@im.todus.cu' i='123'><k xmlns='x8'/><b>Hola &amp; &lt;ok&gt;</b></m>"
        assertEquals("Hola & <ok>", XProtoCodec.bodyOf(xml))
        assertNull(XProtoCodec.bodyOf("<m o='a@im.todus.cu'/>"))
    }

    @Test
    fun extractJwt_findsTokenInBinaryPayload() {
        val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI1MzUxMjM0NTY3In0.sig_123"
        val raw = byteArrayOf(0x0A, 0x30) + token.toByteArray(Charsets.UTF_8) + byteArrayOf(0x10, 0x01)
        assertEquals(token, XProtoCodec.extractJwt(raw))
        val info = XProtoCodec.decodeJwtInfo(token)
        assertNotNull(info)
        assertTrue(info!!.payloadJson.contains("5351234567"))
    }

    @Test
    fun stanzaExtractor_handlesChunkedAndSelfClosingStanzas() {
        val extractor = XProtoCodec.StanzaExtractor()
        assertTrue(extractor.feed("<iq i='1' t='result'><query").isEmpty())
        val first = extractor.feed("/></iq><presence f='x'/><m o='a' f='b'><b>hi</b></m>")
        assertEquals(3, first.size)
        assertEquals(StanzaKind.IQ, first[0].first)
        assertEquals(StanzaKind.PRESENCE, first[1].first)
        assertEquals(StanzaKind.MESSAGE, first[2].first)
        assertEquals("hi", XProtoCodec.bodyOf(first[2].second))
    }

    @Test
    fun parseTurnCredentials_extractsAttributesAndTags() {
        val xml = "<iq i='ab' t='result'><query xmlns='todus:turn:cred' username='u1' password='p1'><host>turn.todus.cu</host><port>3478</port></query></iq>"
        val parsed = XProtoCodec.parseTurnCredentials(xml)
        assertTrue(parsed.fields.any { it.first == "username" && it.second == "u1" })
        assertTrue(parsed.fields.any { it.first == "host" && it.second == "turn.todus.cu" })
        assertTrue(parsed.fields.any { it.first == "port" && it.second == "3478" })
    }

    @Test
    fun md5Resource_matchesPythonFormat() {
        val res = XProtoCodec.computeResource("5351234567", "_Server")
        assertTrue(res.endsWith("_Server"))
        assertEquals(32 + "_Server".length, res.length)
    }
}
