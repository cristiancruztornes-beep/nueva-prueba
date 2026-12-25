package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.xproto.AcceptSignal
import com.example.xproto.ConnectionState
import com.example.xproto.LogLevel
import com.example.xproto.StanzaItem
import com.example.xproto.TodusAuthClient
import com.example.xproto.TodusXmppClient
import com.example.xproto.TodusXmppListener
import com.example.xproto.TunnelStage
import com.example.xproto.XProtoCodec
import com.example.xproto.XProtoConfig
import com.example.xproto.XProtoDefaults
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.PeerConnection
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class ToDusVpnService : VpnService(), TodusXmppListener, WebRtcTunnelListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val authClient = TodusAuthClient()
    private val xmppClient = TodusXmppClient(this)
    private lateinit var webrtcClient: WebRtcTunnelClient

    private val stopping = AtomicBoolean(false)
    private var connectJob: Job? = null
    private var tunReaderJob: Job? = null
    private var pingLoopJob: Job? = null
    private var telemetryJob: Job? = null

    @Volatile
    private var tunInterface: ParcelFileDescriptor? = null

    @Volatile
    private var tunOutput: FileOutputStream? = null

    @Volatile
    private var bridge: TunPacketBridge? = null

    @Volatile
    private var acceptDeferred: CompletableDeferred<AcceptSignal>? = null

    @Volatile
    private var answerDeferred: CompletableDeferred<String>? = null

    @Volatile
    private var dcOpenDeferred: CompletableDeferred<Unit>? = null

    override fun onCreate() {
        super.onCreate()
        webrtcClient = WebRtcTunnelClient(this, this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                TunnelRuntimeBus.emitLog(LogLevel.INFO, "[vpn] deteniendo por acción del usuario")
                stopTunnelAndService("Túnel detenido por el usuario.")
                return START_NOT_STICKY
            }

            ACTION_START -> {
                stopping.set(false)
                val phone = intent.getStringExtra(EXTRA_PHONE).orEmpty()
                val secret = intent.getStringExtra(EXTRA_SECRET).orEmpty()
                val jwt = intent.getStringExtra(EXTRA_JWT).orEmpty()
                val host = intent.getStringExtra(EXTRA_HOST).orEmpty().ifBlank { XProtoDefaults.HOST }
                val port = intent.getIntExtra(EXTRA_PORT, XProtoDefaults.PORT)
                val authUrl = intent.getStringExtra(EXTRA_AUTH_URL).orEmpty().ifBlank { XProtoDefaults.AUTH_URL }
                val userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty().ifBlank { XProtoDefaults.USER_AGENT }
                val verifyTls = intent.getBooleanExtra(EXTRA_VERIFY_TLS, false)
                val xmppTimeoutSec = intent.getIntExtra(EXTRA_XMPP_TIMEOUT_SEC, XProtoDefaults.DEFAULT_TIMEOUT_SEC)
                val serverPhone = XProtoCodec.normalizeTodusPhone(intent.getStringExtra(EXTRA_SERVER_PHONE).orEmpty())
                val dnsServer = intent.getStringExtra(EXTRA_DNS_SERVER).orEmpty().ifBlank { XProtoDefaults.DEFAULT_DNS }
                val signalTimeoutSec = intent.getIntExtra(EXTRA_SIGNAL_TIMEOUT_SEC, XProtoDefaults.DEFAULT_SIGNAL_TIMEOUT_SEC)
                val autoPing = intent.getBooleanExtra(EXTRA_AUTO_PING, true)
                val maxChunk = intent.getIntExtra(EXTRA_MAX_CHUNK, TunnelFrameType.MAX_CHUNK)

                startForeground(NOTIFICATION_ID, buildNotification("Iniciando túnel rtcvpn…"))

                val config = XProtoConfig(
                    phone = phone,
                    secret = secret,
                    jwt = jwt,
                    host = host,
                    port = port,
                    authUrl = authUrl,
                    resSuffix = XProtoDefaults.DEFAULT_RES_SUFFIX,
                    userAgent = userAgent,
                    verifyTls = verifyTls,
                    timeoutSec = xmppTimeoutSec,
                    keepAliveEnabled = true,
                )

                connectJob?.cancel()
                connectJob = scope.launch {
                    runTunnelLifecycle(
                        config = config,
                        serverPhone = serverPhone,
                        dnsServer = dnsServer,
                        signalTimeoutMs = signalTimeoutSec.coerceIn(10, 90) * 1000L,
                        autoPing = autoPing,
                        maxChunk = maxChunk,
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runTunnelLifecycle(
        config: XProtoConfig,
        serverPhone: String,
        dnsServer: String,
        signalTimeoutMs: Long,
        autoPing: Boolean,
        maxChunk: Int,
    ) {
        try {
            cleanupResources()
            val clientPhone = config.cleanPhone
            if (clientPhone.isBlank()) {
                throw IllegalArgumentException("Falta el número de cliente.")
            }
            if (serverPhone.isBlank()) {
                throw IllegalArgumentException("Falta el número del servidor (rtc_server_phone).")
            }

            // 1. Auth JWT
            var jwt = config.jwt.trim()
            val effectiveSecret = config.secret.ifBlank { XProtoCodec.randomSecret(32) }
            if (jwt.isBlank()) {
                updateStage(TunnelStage.AUTH, "Obteniendo JWT en auth.todus.cu…")
                TunnelRuntimeBus.emitLog(LogLevel.AUTH, "[vpn] solicitando JWT para $clientPhone…")
                val res = authClient.fetchAuthToken(
                    phone = clientPhone,
                    secret = effectiveSecret,
                    authUrl = config.authUrl,
                    userAgent = config.userAgent,
                )
                jwt = res.jwt
                TunnelRuntimeBus.emitLog(LogLevel.AUTH, "[vpn] JWT listo (${jwt.length} chars)")
            }

            // 2. XMPP TLS connect (retry once with fresh JWT if a cached JWT was rejected)
            updateStage(TunnelStage.XMPP_CONNECTING, "Conectando XMPP TLS a ${config.host}:${config.port}…")
            var activeCfg = config.copy(phone = clientPhone, jwt = jwt, resSuffix = XProtoDefaults.DEFAULT_RES_SUFFIX)
            try {
                xmppClient.connect(activeCfg)
            } catch (authErr: Exception) {
                if (config.jwt.isNotBlank() && authErr.message?.contains("rechazada", ignoreCase = true) == true) {
                    TunnelRuntimeBus.emitLog(LogLevel.WARN, "[vpn] JWT previo rechazado, renovando token…")
                    updateStage(TunnelStage.AUTH, "Renovando JWT en auth.todus.cu…")
                    val res = authClient.fetchAuthToken(
                        phone = clientPhone,
                        secret = effectiveSecret,
                        authUrl = config.authUrl,
                        userAgent = config.userAgent,
                    )
                    jwt = res.jwt
                    activeCfg = activeCfg.copy(jwt = jwt)
                    updateStage(TunnelStage.XMPP_CONNECTING, "Reconectando XMPP TLS a ${config.host}:${config.port}…")
                    xmppClient.connect(activeCfg)
                } else {
                    throw authErr
                }
            }
            TunnelRuntimeBus.emitLog(LogLevel.INFO, "[xmpp] sesión iniciada como ${activeCfg.fullJid}")

            // 3. CALL -> ACCEPT
            val serverBaseJid = "$serverPhone@${config.host.trim()}"
            acceptDeferred = CompletableDeferred()
            updateStage(TunnelStage.CALLING, "Enviando CALL:$clientPhone a $serverBaseJid…")
            val callBody = SignalingCodec.buildCallMessage(clientPhone)
            xmppClient.sendMessage(serverBaseJid, callBody)
            TunnelRuntimeBus.emitSignal(false, serverBaseJid, callBody)
            TunnelRuntimeBus.emitLog(LogLevel.TX, "[rtc] CALL enviado a $serverBaseJid")

            val accept = withTimeoutOrNull(signalTimeoutMs) {
                acceptDeferred?.await()
            } ?: throw IllegalStateException("Timeout esperando ACCEPT de $serverBaseJid")

            val expandedTurnUris = SignalingCodec.expandTurnUris(accept.turn.uris)
            TunnelRuntimeBus.emitLog(
                LogLevel.RX,
                "[rtc] llamada aceptada por ${accept.serverPhone} (${accept.serverJid}), turn=$expandedTurnUris",
            )
            TunnelRuntimeBus.updateState {
                it.copy(
                    serverJid = accept.serverJid,
                    turnUris = expandedTurnUris,
                )
            }

            // 4. WebRTC PeerConnection (RELAY) + DataChannel "todus-vpn" + OFFER -> ANSWER
            dcOpenDeferred = CompletableDeferred()
            answerDeferred = CompletableDeferred()
            updateStage(TunnelStage.NEGOTIATING_RTC, "Generando OFFER WebRTC (relay-only)…")

            val offerSdp = webrtcClient.createPeerAndOffer(
                turn = accept.turn,
                iceGatherTimeoutMs = 12_000L,
            )
            val offerMsg = SignalingCodec.buildOfferMessage(offerSdp)
            xmppClient.sendMessage(accept.serverJid, offerMsg)
            TunnelRuntimeBus.emitSignal(false, accept.serverJid, "OFFER:(${offerSdp.length} chars)")
            TunnelRuntimeBus.emitLog(LogLevel.TX, "[rtc] OFFER enviado (${offerSdp.length} chars) a ${accept.serverJid}")

            updateStage(TunnelStage.NEGOTIATING_RTC, "Esperando ANSWER de ${accept.serverPhone}…")
            val answerSdp = withTimeoutOrNull(signalTimeoutMs) {
                answerDeferred?.await()
            } ?: throw IllegalStateException("timeout esperando el ANSWER del servidor")

            webrtcClient.setRemoteAnswer(answerSdp)

            // 5. Wait for DataChannel "todus-vpn" OPEN
            updateStage(TunnelStage.OPENING_DC, "Abriendo DataChannel 'todus-vpn' (TURN relay)…")
            val opened = withTimeoutOrNull(signalTimeoutMs) {
                dcOpenDeferred?.await()
                true
            } ?: false
            if (!opened) {
                throw IllegalStateException("Timeout abriendo DataChannel 'todus-vpn' sobre TURN")
            }

            // Send READY informative signal matching rtcvpn_server.py
            try {
                xmppClient.sendMessage(accept.serverJid, SignalingCodec.READY_MESSAGE)
                TunnelRuntimeBus.emitSignal(false, accept.serverJid, SignalingCodec.READY_MESSAGE)
            } catch (_: Exception) {
            }

            // 6. Create TunPacketBridge & establish Android TUN interface
            val packetBridge = TunPacketBridge(
                maxChunkBytes = maxChunk,
                writeTunPacket = { pkt -> writePacketToTun(pkt) },
                sendFrameBytes = { frame -> webrtcClient.sendBinary(frame) },
                onLog = { level, msg -> TunnelRuntimeBus.emitLog(level, msg) },
                onStatsChanged = { tx, rx, streams ->
                    TunnelRuntimeBus.updateState {
                        it.copy(bytesTx = tx, bytesRx = rx, activeStreams = streams)
                    }
                },
                onPongReceived = { rtt ->
                    TunnelRuntimeBus.updateState {
                        it.copy(lastPongRttMs = rtt)
                    }
                },
            )
            bridge = packetBridge
            TunnelRuntimeBus.activeBridge = packetBridge

            establishTunInterface(dnsServer)

            val now = System.currentTimeMillis()
            TunnelRuntimeBus.updateState {
                it.copy(
                    stage = TunnelStage.ACTIVE,
                    statusDetail = "Túnel activo con ${accept.serverPhone} (TURN relay)",
                    connectedAtMs = now,
                    errorMessage = null,
                    dataChannelState = "open",
                )
            }
            TunnelRuntimeBus.emitLog(
                LogLevel.INFO,
                "[rtc] túnel activo con ${accept.serverPhone} (TURN relay)",
            )
            TunnelRuntimeBus.emitLog(
                LogLevel.INFO,
                "[*] VPN activa: tráfico IPv4/TCP y DNS enrutados por todus-vpn",
            )
            updateNotification("Conectado a ${accept.serverPhone} · TURN relay")

            // Send initial PING right away for RTT readout and start 1 Hz traffic telemetry
            packetBridge.sendPing()
            startTelemetryLoop(packetBridge)
            if (autoPing) {
                startPingLoop(packetBridge)
            }
        } catch (e: Exception) {
            if (!stopping.get()) {
                val stats = try {
                    webrtcClient.collectIceStatsSummary(800L)
                } catch (_: Exception) {
                    null
                }
                if (!stats.isNullOrBlank()) {
                    TunnelRuntimeBus.emitLog(LogLevel.WARN, "[rtc-stats] $stats")
                }
                val baseMsg = e.message ?: e::class.java.simpleName
                val nativeDiag = webrtcClient.lastIceDiagnostic
                val msg = buildString {
                    append(baseMsg)
                    if (!nativeDiag.isNullOrBlank() && !baseMsg.contains(nativeDiag)) {
                        append(" · ").append(nativeDiag)
                    }
                    if (!stats.isNullOrBlank()) {
                        append(" · ").append(stats)
                    }
                }
                TunnelRuntimeBus.emitLog(LogLevel.ERROR, "[vpn] $msg")
                TunnelRuntimeBus.setError(msg)
                cleanupResources()
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private fun establishTunInterface(dnsServer: String) {
        val builder = Builder()
            .setSession("XProto rtcvpn")
            .setMtu(1400)
            .addAddress("10.8.0.2", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dnsServer.trim().ifEmpty { XProtoDefaults.DEFAULT_DNS })
            .setBlocking(true)

        // CRITICAL: exclude our own app so XMPP, Auth, and WebRTC TURN never loop into TUN
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: Exception) {
            TunnelRuntimeBus.emitLog(LogLevel.WARN, "[vpn] no se pudo excluir paquete: ${e.message}")
        }

        val pfd = builder.establish()
            ?: throw IllegalStateException("Android VpnService no pudo crear la interfaz TUN (permiso revocado).")

        tunInterface = pfd
        tunOutput = FileOutputStream(pfd.fileDescriptor)

        tunReaderJob?.cancel()
        tunReaderJob = scope.launch {
            val input = FileInputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)
            while (isActive && !stopping.get()) {
                try {
                    val read = input.read(buffer)
                    if (read > 0) {
                        bridge?.handleOutboundTunPacket(buffer, read)
                    } else if (read < 0) {
                        break
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun writePacketToTun(packet: ByteArray) {
        val out = tunOutput ?: return
        try {
            synchronized(out) {
                out.write(packet)
            }
        } catch (_: Exception) {
        }
    }

    private fun startPingLoop(packetBridge: TunPacketBridge) {
        pingLoopJob?.cancel()
        pingLoopJob = scope.launch {
            while (isActive && !stopping.get()) {
                delay(20_000L)
                if (stopping.get() || !webrtcClient.isDataChannelOpen) break
                packetBridge.sendPing()
            }
        }
    }

    private fun startTelemetryLoop(packetBridge: TunPacketBridge) {
        telemetryJob?.cancel()
        TunnelRuntimeBus.clearTrafficHistory()
        telemetryJob = scope.launch {
            var prevTimeMs = System.currentTimeMillis()
            var prevTx = packetBridge.currentTxBytes()
            var prevRx = packetBridge.currentRxBytes()
            // Emit initial baseline sample at t=0
            TunnelRuntimeBus.appendTrafficSample(
                TrafficSample(
                    timestampMs = prevTimeMs,
                    txRateBps = 0.0,
                    rxRateBps = 0.0,
                    totalTxBytes = prevTx,
                    totalRxBytes = prevRx,
                ),
            )
            while (isActive && !stopping.get()) {
                delay(1_000L)
                if (stopping.get()) break
                val nowMs = System.currentTimeMillis()
                val curTx = packetBridge.currentTxBytes()
                val curRx = packetBridge.currentRxBytes()
                val sample = TrafficTelemetry.computeSample(
                    nowMs = nowMs,
                    currentTxBytes = curTx,
                    currentRxBytes = curRx,
                    prevTimestampMs = prevTimeMs,
                    prevTxBytes = prevTx,
                    prevRxBytes = prevRx,
                )
                TunnelRuntimeBus.appendTrafficSample(sample)
                prevTimeMs = nowMs
                prevTx = curTx
                prevRx = curRx
            }
        }
    }

    private fun updateStage(stage: TunnelStage, detail: String) {
        TunnelRuntimeBus.updateState {
            it.copy(
                stage = stage,
                statusDetail = detail,
                errorMessage = null,
            )
        }
        updateNotification(detail)
    }

    private fun cleanupResources() {
        telemetryJob?.cancel()
        telemetryJob = null
        pingLoopJob?.cancel()
        pingLoopJob = null
        tunReaderJob?.cancel()
        tunReaderJob = null

        try {
            bridge?.closeAll()
        } catch (_: Exception) {
        }
        bridge = null
        TunnelRuntimeBus.activeBridge = null

        try {
            tunOutput?.close()
        } catch (_: Exception) {
        }
        tunOutput = null

        try {
            tunInterface?.close()
        } catch (_: Exception) {
        }
        tunInterface = null

        try {
            webrtcClient.close()
        } catch (_: Exception) {
        }
        try {
            xmppClient.disconnect(emitState = false)
        } catch (_: Exception) {
        }
    }

    private fun stopTunnelAndService(reason: String) {
        if (stopping.getAndSet(true)) return
        connectJob?.cancel()
        connectJob = null
        acceptDeferred?.cancel()
        answerDeferred?.cancel()
        dcOpenDeferred?.cancel()
        cleanupResources()
        TunnelRuntimeBus.resetToIdle(reason)
        stopForegroundCompat()
        stopSelf()
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onRevoke() {
        super.onRevoke()
        TunnelRuntimeBus.emitLog(LogLevel.WARN, "[vpn] permiso VPN revocado por el sistema")
        stopTunnelAndService("Permiso VPN revocado.")
    }

    override fun onDestroy() {
        stopping.set(true)
        cleanupResources()
        scope.cancel()
        super.onDestroy()
    }

    // ---------- TodusXmppListener ----------
    override fun onStateChanged(state: ConnectionState) = Unit

    override fun onLog(level: LogLevel, message: String) {
        TunnelRuntimeBus.emitLog(level, message)
    }

    override fun onStanzaInbox(item: StanzaItem) = Unit

    override fun onMessageReceived(body: String, fromJid: String, rawXml: String, stanzaId: String) {
        when {
            body.startsWith("ACCEPT:") -> {
                TunnelRuntimeBus.emitSignal(true, fromJid, body.take(240))
                val accept = SignalingCodec.parseAccept(body)
                if (accept != null) {
                    acceptDeferred?.complete(accept)
                } else {
                    TunnelRuntimeBus.emitLog(LogLevel.ERROR, "[rtc] ACCEPT inválido: ${body.take(200)}")
                    acceptDeferred?.completeExceptionally(IllegalStateException("ACCEPT con JSON inválido"))
                }
            }

            body.startsWith("ANSWER:") -> {
                val sdp = SignalingCodec.extractAnswerSdp(body)
                TunnelRuntimeBus.emitSignal(true, fromJid, "ANSWER:(${sdp?.length ?: 0} chars)")
                if (!sdp.isNullOrBlank()) {
                    answerDeferred?.complete(sdp)
                } else {
                    answerDeferred?.completeExceptionally(IllegalStateException("ANSWER SDP vacío"))
                }
            }

            else -> {
                TunnelRuntimeBus.emitLog(LogLevel.RX, "[sig] <- $fromJid: ${body.take(100)}")
            }
        }
    }

    // ---------- WebRtcTunnelListener ----------
    override fun onDataChannelStateChanged(state: DataChannel.State) {
        TunnelRuntimeBus.updateState {
            it.copy(dataChannelState = state.name.lowercase())
        }
        when (state) {
            DataChannel.State.OPEN -> dcOpenDeferred?.complete(Unit)
            DataChannel.State.CLOSED -> {
                if (!stopping.get() && TunnelRuntimeBus.state.value.isActive) {
                    TunnelRuntimeBus.emitLog(LogLevel.WARN, "[dc] DataChannel cerrado; deteniendo VPN")
                    stopTunnelAndService("DataChannel cerrado por el servidor.")
                }
            }
            else -> Unit
        }
    }

    override fun onDataChannelBinaryMessage(data: ByteArray) {
        bridge?.handleIncomingDcMessage(data)
    }

    override fun onIceConnectionStateChanged(state: PeerConnection.IceConnectionState) {
        if (state == PeerConnection.IceConnectionState.FAILED && !stopping.get()) {
            handleRtcConnectionFailure("Conexión WebRTC ICE fallida sobre TURN")
        }
    }

    override fun onPeerConnectionStateChanged(state: PeerConnection.PeerConnectionState) {
        if (state == PeerConnection.PeerConnectionState.FAILED && !stopping.get()) {
            handleRtcConnectionFailure("PeerConnection WebRTC falló sobre TURN")
        }
    }

    private fun handleRtcConnectionFailure(prefix: String) {
        val diag = webrtcClient.lastIceDiagnostic?.let { " ($it)" } ?: ""
        val msg = "$prefix$diag"
        val deferred = dcOpenDeferred
        if (deferred != null && !deferred.isCompleted) {
            // Let runTunnelLifecycle catch block collect RTCStats while PeerConnection is still alive
            deferred.completeExceptionally(IllegalStateException(msg))
            return
        }
        if (TunnelRuntimeBus.state.value.isActive && !stopping.getAndSet(true)) {
            scope.launch {
                val stats = try {
                    webrtcClient.collectIceStatsSummary(800L)
                } catch (_: Exception) {
                    null
                }
                if (!stats.isNullOrBlank()) {
                    TunnelRuntimeBus.emitLog(LogLevel.WARN, "[rtc-stats] $stats")
                }
                val fullMsg = if (!stats.isNullOrBlank()) "$msg · $stats" else msg
                TunnelRuntimeBus.emitLog(LogLevel.ERROR, "[rtc] $fullMsg")
                TunnelRuntimeBus.setError(fullMsg)
                cleanupResources()
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    // ---------- Notifications ----------
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.vpn_notif_channel_desc)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ToDusVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.vpn_notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.vpn_notif_disconnect), stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_START = "com.example.vpn.ACTION_START"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP"
        private const val CHANNEL_ID = "xproto_vpn_channel"
        private const val NOTIFICATION_ID = 4201

        const val EXTRA_PHONE = "phone"
        const val EXTRA_SECRET = "secret"
        const val EXTRA_JWT = "jwt"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_AUTH_URL = "auth_url"
        const val EXTRA_USER_AGENT = "user_agent"
        const val EXTRA_VERIFY_TLS = "verify_tls"
        const val EXTRA_XMPP_TIMEOUT_SEC = "xmpp_timeout_sec"
        const val EXTRA_SERVER_PHONE = "server_phone"
        const val EXTRA_DNS_SERVER = "dns_server"
        const val EXTRA_SIGNAL_TIMEOUT_SEC = "signal_timeout_sec"
        const val EXTRA_AUTO_PING = "auto_ping"
        const val EXTRA_MAX_CHUNK = "max_chunk"

        fun createStartIntent(
            context: Context,
            config: com.example.xproto.XProtoConfig,
            tunnelConfig: com.example.xproto.TunnelConfig,
        ): Intent = Intent(context, ToDusVpnService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_PHONE, config.cleanPhone)
            putExtra(EXTRA_SECRET, config.secret)
            putExtra(EXTRA_JWT, config.jwt)
            putExtra(EXTRA_HOST, config.host)
            putExtra(EXTRA_PORT, config.port)
            putExtra(EXTRA_AUTH_URL, config.authUrl)
            putExtra(EXTRA_USER_AGENT, config.userAgent)
            putExtra(EXTRA_VERIFY_TLS, config.verifyTls)
            putExtra(EXTRA_XMPP_TIMEOUT_SEC, config.timeoutSec)
            putExtra(EXTRA_SERVER_PHONE, tunnelConfig.cleanServerPhone)
            putExtra(EXTRA_DNS_SERVER, tunnelConfig.dnsServer)
            putExtra(EXTRA_SIGNAL_TIMEOUT_SEC, tunnelConfig.signalTimeoutSec)
            putExtra(EXTRA_AUTO_PING, tunnelConfig.autoPingEnabled)
            putExtra(EXTRA_MAX_CHUNK, tunnelConfig.maxChunkBytes)
        }

        fun createStopIntent(context: Context): Intent =
            Intent(context, ToDusVpnService::class.java).setAction(ACTION_STOP)
    }
}
