package com.example.xproto

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

interface TodusXmppListener {
    fun onStateChanged(state: ConnectionState)
    fun onLog(level: LogLevel, message: String)
    fun onStanzaInbox(item: StanzaItem)
    fun onMessageReceived(body: String, fromJid: String, rawXml: String, stanzaId: String)
}

/**
 * Full Kotlin implementation of `TodusXmpp` from xproto.py.
 * Supports raw TLS socket handshake, SASL PLAIN auth, resource binding,
 * streaming stanza extraction, sync/async IQ requests, TURN credentials,
 * messaging, ping keepalive, and clean stream teardown.
 */
class TodusXmppClient(
    private val listener: TodusXmppListener,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Any()
    private val running = AtomicBoolean(false)
    private val iqWaiters = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val extractor = XProtoCodec.StanzaExtractor()

    @Volatile
    private var socket: SSLSocket? = null

    @Volatile
    private var outputStream: OutputStream? = null

    @Volatile
    private var activeConfig: XProtoConfig? = null

    private var readerJob: Job? = null
    private var keepAliveJob: Job? = null

    val isConnected: Boolean get() = running.get() && socket?.isClosed == false

    suspend fun connect(config: XProtoConfig) = withContext(Dispatchers.IO) {
        disconnect(emitState = false)

        val phone = config.cleanPhone
        val host = config.host.trim()
        val jwt = config.jwt.trim()
        require(phone.isNotEmpty()) { "Ingresa un número de teléfono." }
        require(host.isNotEmpty()) { "Ingresa el host XMPP." }
        require(jwt.isNotEmpty()) { "Obtén o pega un JWT antes de conectar." }

        activeConfig = config
        extractor.clear()

        val timeoutMs = config.timeoutSec.coerceIn(5, 60) * 1000
        var rawSocket: Socket? = null
        var tlsSocket: SSLSocket? = null

        try {
            listener.onStateChanged(ConnectionState.ConnectingTls)
            listener.onLog(
                LogLevel.TLS,
                "Conectando TCP $host:${config.port} (verifyTls=${config.verifyTls})…",
            )

            rawSocket = Socket()
            rawSocket.tcpNoDelay = true
            rawSocket.connect(InetSocketAddress(host, config.port), timeoutMs)

            val factory = buildSocketFactory(config.verifyTls)
            tlsSocket = (factory.createSocket(rawSocket, host, config.port, true) as SSLSocket).apply {
                soTimeout = 500
                if (config.verifyTls) {
                    val params = sslParameters
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    sslParameters = params
                }
                startHandshake()
            }

            socket = tlsSocket
            outputStream = tlsSocket.outputStream
            val input = tlsSocket.inputStream

            val session = tlsSocket.session
            listener.onLog(
                LogLevel.TLS,
                "TLS activo: ${session.protocol} / ${session.cipherSuite}",
            )

            // 1. Open stream
            val openStream = XProtoCodec.buildOpenStream(host)
            sendRaw(openStream)
            waitFor(input, listOf("<stream:features"), timeoutMs.toLong())

            // 2. SASL PLAIN auth
            listener.onStateChanged(ConnectionState.Authenticating)
            val authStanza = XProtoCodec.buildAuthStanza(phone, jwt)
            sendRaw(authStanza, logPreview = "<ah xmlns='ah:ns' e='PLAIN'>[BASE64 ${jwt.length} chars]</ah>")
            val authResp = waitFor(input, listOf("<ok", "<not-authorized", "<failure"), timeoutMs.toLong())
            val afterOk = authResp.substringAfterLast("<ok")
            if (afterOk.contains("<not-authorized") || authResp.contains("<failure")) {
                throw IllegalStateException("auth XMPP rechazada: ${authResp.takeLast(200)}")
            }
            listener.onLog(LogLevel.AUTH, "SASL PLAIN aceptado (<ok>)")

            // 3. Restart stream
            sendRaw(openStream)
            waitFor(input, listOf("<stream:features"), timeoutMs.toLong())

            // 4. Bind resource & initial ping
            listener.onStateChanged(ConnectionState.Binding)
            val resource = config.resource
            val bindStanza = XProtoCodec.buildBindStanza(resource)
            sendRaw(bindStanza)
            sendRaw("<p/>")

            running.set(true)
            val fullJid = config.fullJid
            listener.onLog(LogLevel.INFO, "Conectado como $fullJid")
            listener.onStateChanged(ConnectionState.Connected(fullJid, System.currentTimeMillis()))

            startReaderLoop(input)
            if (config.keepAliveEnabled) {
                startKeepAliveLoop()
            }
        } catch (e: Exception) {
            running.set(false)
            try {
                tlsSocket?.close()
            } catch (_: Exception) {
            }
            try {
                rawSocket?.close()
            } catch (_: Exception) {
            }
            socket = null
            outputStream = null
            val msg = e.message ?: e::class.java.simpleName
            listener.onLog(LogLevel.ERROR, "Error de conexión: $msg")
            listener.onStateChanged(ConnectionState.Error(msg))
            throw e
        }
    }

    private fun buildSocketFactory(verifyTls: Boolean): SSLSocketFactory {
        if (verifyTls) {
            return SSLSocketFactory.getDefault() as SSLSocketFactory
        }
        // Matches xproto.py verify=False option strictly for lab/server testing
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            },
        )
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, trustAll, SecureRandom())
        return ctx.socketFactory
    }

    private fun sendRaw(data: String, logPreview: String = data) {
        val out = outputStream ?: throw IllegalStateException("Socket XMPP no conectado.")
        synchronized(writeLock) {
            out.write(data.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        listener.onLog(LogLevel.TX, logPreview)
    }

    private fun waitFor(input: InputStream, needles: List<String>, timeoutMs: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        val buf = StringBuilder()
        val chunk = ByteArray(65536)

        while (System.currentTimeMillis() < deadline) {
            try {
                val read = input.read(chunk)
                if (read == -1) {
                    throw IllegalStateException("Conexión cerrada por el servidor.")
                }
                if (read > 0) {
                    val str = String(chunk, 0, read, Charsets.UTF_8)
                    buf.append(str)
                    listener.onLog(LogLevel.RX, str.take(320))
                    val current = buf.toString()
                    if (needles.any { current.contains(it) }) {
                        return current
                    }
                }
            } catch (_: SocketTimeoutException) {
                // Keep looping until deadline
            }
        }
        throw SocketTimeoutException("no llego $needles; recibido=${buf.toString().take(300)}")
    }

    private fun startReaderLoop(input: InputStream) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val buffer = ByteArray(65536)
            while (isActive && running.get()) {
                try {
                    val read = input.read(buffer)
                    if (read == -1) {
                        listener.onLog(LogLevel.WARN, "[xmpp] servidor cerró el stream")
                        break
                    }
                    if (read > 0) {
                        val chunk = String(buffer, 0, read, Charsets.UTF_8)
                        val stanzas = extractor.feed(chunk)
                        stanzas.forEach { (kind, xml) ->
                            dispatch(kind, xml)
                        }
                    }
                } catch (_: SocketTimeoutException) {
                    // Normal poll timeout matching _recv_some(0.5)
                } catch (e: Exception) {
                    if (running.get()) {
                        listener.onLog(LogLevel.ERROR, "[xmpp] error lector: ${e.message}")
                    }
                    break
                }
            }

            val wasRunning = running.getAndSet(false)
            listener.onLog(LogLevel.INFO, "[xmpp] reader termina")
            if (wasRunning) {
                failPendingWaiters(IllegalStateException("Conexión XMPP cerrada."))
                listener.onStateChanged(ConnectionState.Disconnected)
            }
        }
    }

    private fun startKeepAliveLoop() {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && running.get()) {
                delay(25_000L)
                if (!running.get()) break
                try {
                    sendRaw("<p/>")
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun dispatch(kind: StanzaKind, elem: String) {
        when (kind) {
            StanzaKind.IQ -> {
                val id = XProtoCodec.extractStanzaId(elem)
                val waiter = id?.let { iqWaiters.remove(it) }
                if (waiter != null) {
                    listener.onLog(LogLevel.RX, elem)
                    waiter.complete(elem)
                    return
                }
                listener.onLog(LogLevel.RX, elem)
                listener.onStanzaInbox(StanzaItem(kind = StanzaKind.IQ, xml = elem))
            }

            StanzaKind.MESSAGE -> {
                listener.onLog(LogLevel.RX, elem)
                listener.onStanzaInbox(StanzaItem(kind = StanzaKind.MESSAGE, xml = elem))
                val body = XProtoCodec.bodyOf(elem)
                if (body != null) {
                    val from = XProtoCodec.extractSenderJid(elem)
                    val stanzaId = XProtoCodec.extractStanzaId(elem) ?: XProtoCodec.randomId(12)
                    listener.onMessageReceived(body, from, elem, stanzaId)
                }
            }

            StanzaKind.PRESENCE -> {
                listener.onLog(LogLevel.RX, elem)
                listener.onStanzaInbox(StanzaItem(kind = StanzaKind.PRESENCE, xml = elem))
            }
        }
    }

    suspend fun sendMessage(toJid: String, body: String): Pair<String, String> = withContext(Dispatchers.IO) {
        ensureConnected()
        val id = XProtoCodec.randomId(16)
        val stanza = XProtoCodec.buildMessageStanza(toJid.trim(), body, id)
        sendRaw(stanza)
        id to stanza
    }

    suspend fun sendPing() = withContext(Dispatchers.IO) {
        ensureConnected()
        sendRaw("<p/>")
    }

    /**
     * Exact Kotlin port of `iq_send(payload, to, typ)` returning a Deferred<String> and stanza metadata.
     */
    fun sendIqAsync(
        payload: String,
        to: String?,
        type: String = "get",
    ): Pair<Triple<String, String, Long>, Deferred<String>> {
        val rid = XProtoCodec.randomId(10)
        val stanza = XProtoCodec.buildIqStanza(rid, type, to, payload)
        val startedAt = System.currentTimeMillis()
        val deferred = CompletableDeferred<String>()

        if (!isConnected) {
            deferred.completeExceptionally(IllegalStateException("Socket XMPP no conectado."))
            return Triple(rid, stanza, startedAt) to deferred
        }

        iqWaiters[rid] = deferred
        scope.launch {
            try {
                sendRaw(stanza)
            } catch (e: Exception) {
                iqWaiters.remove(rid)
                deferred.completeExceptionally(e)
            }
        }
        return Triple(rid, stanza, startedAt) to deferred
    }

    /**
     * Exact Kotlin port of `iq(payload, to, typ, timeout)`.
     */
    suspend fun sendIq(
        payload: String,
        to: String?,
        type: String = "get",
        timeoutMs: Long = 15_000L,
    ): Pair<Triple<String, String, Long>, String> = withContext(Dispatchers.IO) {
        ensureConnected()
        val (meta, deferred) = sendIqAsync(payload, to, type)
        val response = try {
            withTimeout(timeoutMs) {
                deferred.await()
            }
        } catch (e: Exception) {
            iqWaiters.remove(meta.first)
            throw e
        }
        meta to response
    }

    /**
     * Exact Kotlin port of `turn_credentials()`.
     */
    suspend fun requestTurnCredentials(timeoutMs: Long = 15_000L): Pair<Triple<String, String, Long>, String> {
        val cfg = activeConfig ?: throw IllegalStateException("Socket XMPP no conectado.")
        val to = "${cfg.cleanPhone}@${cfg.host.trim()}"
        return sendIq(XProtoDefaults.TURN_QUERY_XML, to, "get", timeoutMs)
    }

    private fun ensureConnected() {
        if (!isConnected) {
            throw IllegalStateException("No hay conexión XMPP activa.")
        }
    }

    private fun failPendingWaiters(error: Throwable) {
        val iterator = iqWaiters.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.completeExceptionally(error)
            iterator.remove()
        }
    }

    fun disconnect(emitState: Boolean = true) {
        val wasRunning = running.getAndSet(false)
        keepAliveJob?.cancel()
        keepAliveJob = null
        readerJob?.cancel()
        readerJob = null

        if (wasRunning && outputStream != null) {
            try {
                synchronized(writeLock) {
                    outputStream?.write("</stream:stream>".toByteArray(Charsets.UTF_8))
                    outputStream?.flush()
                }
            } catch (_: Exception) {
            }
        }

        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        outputStream = null
        failPendingWaiters(IllegalStateException("Desconectado."))
        if (emitState) {
            listener.onLog(LogLevel.INFO, "Sesión XMPP cerrada")
            listener.onStateChanged(ConnectionState.Disconnected)
        }
    }
}
