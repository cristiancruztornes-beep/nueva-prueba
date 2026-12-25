package com.example.vpn

import android.content.Context
import com.example.xproto.LogLevel
import com.example.xproto.TurnConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.CandidatePairChangeEvent
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.IceCandidateErrorEvent
import org.webrtc.Loggable
import org.webrtc.Logging
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStats
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

interface WebRtcTunnelListener {
    fun onLog(level: LogLevel, message: String)
    fun onDataChannelStateChanged(state: DataChannel.State)
    fun onDataChannelBinaryMessage(data: ByteArray)
    fun onIceConnectionStateChanged(state: PeerConnection.IceConnectionState)
    fun onPeerConnectionStateChanged(state: PeerConnection.PeerConnectionState) = Unit
}

/**
 * WebRTC client compatible with rtcvpn_server.py (aiortc):
 * - Relay-only ICE transport using TURN creds from ACCEPT:{turn:...} (UDP + TCP fallback)
 * - Ordered DataChannel labeled "todus-vpn"
 * - Captures native WebRTC ICE/TURN logs and RTCStats candidate-pair counters for diagnostics
 */
class WebRtcTunnelClient(
    private val context: Context,
    private val listener: WebRtcTunnelListener,
) {
    private val lock = Any()
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null

    @Volatile
    var lastIceDiagnostic: String? = null
        private set

    val isDataChannelOpen: Boolean
        get() = dataChannel?.state() == DataChannel.State.OPEN

    suspend fun createPeerAndOffer(
        turn: TurnConfig,
        iceGatherTimeoutMs: Long = 12_000L,
    ): String {
        close()
        lastIceDiagnostic = null
        nativeInfoCount.set(0)
        verboseNativeLogging = true
        activeLoggerSink = listener
        activeDiagRecorder = { detail ->
            lastIceDiagnostic = detail
        }

        ensureFactoryInitialized(context.applicationContext)

        val factory = sharedFactory ?: throw IllegalStateException("No se pudo inicializar PeerConnectionFactory")

        val expandedUris = SignalingCodec.expandTurnUris(turn.uris)
        listener.onLog(LogLevel.INFO, "[rtc] TURN URIs configurados: $expandedUris")

        val iceServers = listOf(
            PeerConnection.IceServer.builder(expandedUris)
                .setUsername(turn.username)
                .setPassword(turn.password)
                .createIceServer(),
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            iceTransportsType = PeerConnection.IceTransportsType.RELAY
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            bundlePolicy = PeerConnection.BundlePolicy.BALANCED
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            presumeWritableWhenFullyRelayed = false
        }

        val gatheringDone = CompletableDeferred<Unit>()
        val firstRelayDeferred = CompletableDeferred<Unit>()
        val sawRelayCandidate = AtomicBoolean(false)

        val pcObserver = object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState) {
                listener.onLog(LogLevel.INFO, "[rtc] signaling=$newState")
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                listener.onLog(LogLevel.INFO, "[rtc] iceConnectionState=$newState")
                listener.onIceConnectionStateChanged(newState)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                listener.onLog(LogLevel.INFO, "[rtc] peerConnectionState=$newState")
                listener.onPeerConnectionStateChanged(newState)
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {
                listener.onLog(LogLevel.INFO, "[rtc] iceGatheringState=$newState")
                if (newState == PeerConnection.IceGatheringState.COMPLETE) {
                    gatheringDone.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate) {
                val isRelay = SignalingCodec.isRelayCandidate(candidate.sdp)
                if (isRelay) {
                    sawRelayCandidate.set(true)
                    firstRelayDeferred.complete(Unit)
                    listener.onLog(LogLevel.INFO, "[rtc] candidato relay: ${candidate.sdp}")
                } else {
                    listener.onLog(LogLevel.INFO, "[rtc] candidato ICE: ${candidate.sdp}")
                }
            }

            override fun onIceCandidateError(event: IceCandidateErrorEvent) {
                val detail = "ICE error ${event.errorCode}: ${event.errorText} (${event.url})"
                lastIceDiagnostic = detail
                listener.onLog(LogLevel.WARN, "[rtc] $detail")
            }

            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent) {
                listener.onLog(
                    LogLevel.INFO,
                    "[rtc] par seleccionado (${event.reason}): ${event.local.sdp} <-> ${event.remote.sdp}",
                )
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(dc: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) = Unit
        }

        val pc = factory.createPeerConnection(rtcConfig, pcObserver)
            ?: throw IllegalStateException("createPeerConnection devolvió null")

        val dcInit = DataChannel.Init().apply {
            ordered = true
        }
        val dc = pc.createDataChannel("todus-vpn", dcInit)
            ?: run {
                pc.close()
                pc.dispose()
                throw IllegalStateException("createDataChannel('todus-vpn') devolvió null")
            }

        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) = Unit

                override fun onStateChange() {
                    val state = dc.state()
                    listener.onLog(LogLevel.INFO, "[dc] DataChannel state=$state")
                    if (state == DataChannel.State.OPEN) {
                        verboseNativeLogging = false
                    }
                    listener.onDataChannelStateChanged(state)
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    if (!buffer.binary) return
                    val data = ByteArray(buffer.data.remaining())
                    buffer.data.get(data)
                    listener.onDataChannelBinaryMessage(data)
                }
            },
        )

        synchronized(lock) {
            peerConnection = pc
            dataChannel = dc
        }

        val offerSdp = createOfferAsync(pc)
        setLocalDescriptionAsync(pc, offerSdp)

        // Wait until first relay candidate arrives or gathering finishes,
        // then allow a grace window for secondary transports (UDP + TCP) to complete.
        withTimeoutOrNull(iceGatherTimeoutMs) {
            select<Unit> {
                firstRelayDeferred.onAwait { }
                gatheringDone.onAwait { }
            }
        }
        if (sawRelayCandidate.get() && !gatheringDone.isCompleted) {
            withTimeoutOrNull(2_500L) {
                gatheringDone.await()
            }
        }

        val rawLocalSdp = pc.localDescription?.description
            ?: throw IllegalStateException("localDescription SDP vacío")
        val finalSdp = SignalingCodec.appendEndOfCandidatesIfMissing(rawLocalSdp)
        val (relayCount, otherCount) = SignalingCodec.countSdpCandidates(finalSdp)
        listener.onLog(
            LogLevel.INFO,
            "[rtc] OFFER listo (${finalSdp.length} chars, relay=$relayCount, otros=$otherCount, sawRelay=${sawRelayCandidate.get()})",
        )
        SignalingCodec.extractCandidateLines(finalSdp).forEachIndexed { idx, line ->
            listener.onLog(LogLevel.INFO, "[rtc] OFFER cand[$idx]: $line")
        }
        if (relayCount == 0) {
            val diag = lastIceDiagnostic?.let { ": $it" } ?: ""
            throw IllegalStateException("Sin candidato TURN relay en $expandedUris$diag")
        }
        return finalSdp
    }

    suspend fun setRemoteAnswer(answerSdp: String) {
        val pc = synchronized(lock) { peerConnection }
            ?: throw IllegalStateException("PeerConnection no inicializado")
        val normalizedSdp = SignalingCodec.normalizeSdpLineEndings(answerSdp)
        val (relayCount, otherCount) = SignalingCodec.countSdpCandidates(normalizedSdp)
        listener.onLog(
            LogLevel.INFO,
            "[rtc] aplicando ANSWER (${normalizedSdp.length} chars, relay=$relayCount, otros=$otherCount)",
        )
        val summary = SignalingCodec.extractSdpSummaryLines(normalizedSdp)
        if (summary.isNotEmpty()) {
            listener.onLog(LogLevel.INFO, "[rtc] ANSWER attrs: ${summary.joinToString(" | ")}")
        }
        SignalingCodec.extractCandidateLines(normalizedSdp).forEachIndexed { idx, line ->
            listener.onLog(LogLevel.INFO, "[rtc] ANSWER cand[$idx]: $line")
        }
        if (relayCount == 0) {
            throw IllegalStateException(
                "ANSWER recibido sin candidatos relay (relay=0); verifica conectividad TURN en rtcvpn_server.py",
            )
        }

        val done = CompletableDeferred<Unit>()
        pc.setRemoteDescription(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) = Unit
                override fun onSetSuccess() {
                    done.complete(Unit)
                }
                override fun onCreateFailure(error: String) {
                    done.completeExceptionally(IllegalStateException(error))
                }
                override fun onSetFailure(error: String) {
                    done.completeExceptionally(IllegalStateException("setRemoteDescription fallo: $error"))
                }
            },
            SessionDescription(SessionDescription.Type.ANSWER, normalizedSdp),
        )
        done.await()
    }

    /**
     * Collects a compact ICE/TURN candidate-pair & transport report from the live PeerConnection
     * before closing it. Safe to call from IO coroutine (never blocks WebRTC signaling_thread).
     */
    suspend fun collectIceStatsSummary(timeoutMs: Long = 800L): String? {
        val pc = synchronized(lock) { peerConnection } ?: return null
        val reportDeferred = CompletableDeferred<String>()
        try {
            pc.getStats { report ->
                val statsMap = report.statsMap
                val locals = statsMap.values.filter { it.type == "local-candidate" }
                val remotes = statsMap.values.filter { it.type == "remote-candidate" }
                val pairs = statsMap.values.filter { it.type == "candidate-pair" }
                val transports = statsMap.values.filter { it.type == "transport" }

                fun candDesc(s: RTCStats): String {
                    val m = s.members
                    val type = m["candidateType"] ?: "?"
                    val proto = m["protocol"] ?: "?"
                    val relayProto = m["relayProtocol"]?.let { "/$it" } ?: ""
                    val addr = m["address"] ?: m["ip"] ?: "?"
                    val port = m["port"] ?: "?"
                    return "$type/$proto$relayProto@$addr:$port"
                }

                val pairDetails = pairs.joinToString("; ") { p ->
                    val m = p.members
                    val lid = m["localCandidateId"]?.toString()
                    val rid = m["remoteCandidateId"]?.toString()
                    val lDesc = lid?.let { statsMap[it] }?.let(::candDesc) ?: "?"
                    val rDesc = rid?.let { statsMap[it] }?.let(::candDesc) ?: "?"
                    val state = m["state"] ?: "?"
                    val sent = m["requestsSent"] ?: 0
                    val recv = m["responsesReceived"] ?: 0
                    val reqIn = m["requestsReceived"] ?: 0
                    val respOut = m["responsesSent"] ?: 0
                    "$lDesc->$rDesc[$state sent=$sent recv=$recv in=$reqIn/$respOut]"
                }

                val transportDesc = transports.joinToString("; ") { t ->
                    val m = t.members
                    "ice=${m["iceState"] ?: "?"},dtls=${m["dtlsState"] ?: "?"}"
                }

                val localSummary = locals.joinToString(", ", transform = ::candDesc)
                val remoteSummary = remotes.joinToString(", ", transform = ::candDesc)
                val summary = buildString {
                    append("local=[${localSummary.ifEmpty { "none" }}]")
                    append(" remote=[${remoteSummary.ifEmpty { "none" }}]")
                    if (pairDetails.isNotEmpty()) append(" pairs=[$pairDetails]")
                    if (transportDesc.isNotEmpty()) append(" transport=[$transportDesc]")
                }
                reportDeferred.complete(summary)
            }
        } catch (_: Exception) {
            return null
        }
        return withTimeoutOrNull(timeoutMs) { reportDeferred.await() }
    }

    fun sendBinary(bytes: ByteArray): Boolean {
        val dc = synchronized(lock) { dataChannel } ?: return false
        if (dc.state() != DataChannel.State.OPEN) return false
        val buffer = DataChannel.Buffer(ByteBuffer.wrap(bytes), true)
        return try {
            dc.send(buffer)
        } catch (e: Exception) {
            listener.onLog(LogLevel.ERROR, "[dc] sendBinary error: ${e.message}")
            false
        }
    }

    fun close() {
        verboseNativeLogging = false
        val oldDc: DataChannel?
        val oldPc: PeerConnection?
        synchronized(lock) {
            oldDc = dataChannel
            oldPc = peerConnection
            dataChannel = null
            peerConnection = null
        }
        try {
            oldDc?.unregisterObserver()
            oldDc?.close()
            oldDc?.dispose()
        } catch (_: Exception) {
        }
        try {
            oldPc?.close()
            oldPc?.dispose()
        } catch (_: Exception) {
        }
        if (activeLoggerSink === listener) {
            activeLoggerSink = null
            activeDiagRecorder = null
        }
    }

    private suspend fun createOfferAsync(pc: PeerConnection): SessionDescription {
        val result = CompletableDeferred<SessionDescription>()
        val constraints = MediaConstraints()
        pc.createOffer(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) {
                    result.complete(sdp)
                }
                override fun onSetSuccess() = Unit
                override fun onCreateFailure(error: String) {
                    result.completeExceptionally(IllegalStateException("createOffer fallo: $error"))
                }
                override fun onSetFailure(error: String) {
                    result.completeExceptionally(IllegalStateException(error))
                }
            },
            constraints,
        )
        return result.await()
    }

    private suspend fun setLocalDescriptionAsync(pc: PeerConnection, sdp: SessionDescription) {
        val result = CompletableDeferred<Unit>()
        pc.setLocalDescription(
            object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) = Unit
                override fun onSetSuccess() {
                    result.complete(Unit)
                }
                override fun onCreateFailure(error: String) {
                    result.completeExceptionally(IllegalStateException(error))
                }
                override fun onSetFailure(error: String) {
                    result.completeExceptionally(IllegalStateException("setLocalDescription fallo: $error"))
                }
            },
            sdp,
        )
        result.await()
    }

    companion object {
        @Volatile
        private var factoryInitialized = false

        @Volatile
        private var sharedFactory: PeerConnectionFactory? = null

        @Volatile
        private var activeLoggerSink: WebRtcTunnelListener? = null

        @Volatile
        private var activeDiagRecorder: ((String) -> Unit)? = null

        @Volatile
        private var verboseNativeLogging = true

        private val nativeInfoCount = AtomicInteger(0)
        private val factoryLock = Any()

        private val relevantNativeLogRegex = Regex(
            "turn|stun|ice|dtls|sctp|candidate|permission|allocate|channel|p2p|port|socket|network|error|fail|timeout",
            RegexOption.IGNORE_CASE,
        )

        private val nativeLoggable = Loggable { message, severity, tag ->
            val sink = activeLoggerSink ?: return@Loggable
            val cleanMsg = message.trim()
            if (cleanMsg.isEmpty()) return@Loggable

            when (severity) {
                Logging.Severity.LS_ERROR -> {
                    val line = "$tag: $cleanMsg"
                    if (relevantNativeLogRegex.containsMatchIn(line)) {
                        activeDiagRecorder?.invoke(line.take(180))
                    }
                    sink.onLog(LogLevel.ERROR, "[rtc-native] $line")
                }

                Logging.Severity.LS_WARNING -> {
                    val line = "$tag: $cleanMsg"
                    if (relevantNativeLogRegex.containsMatchIn(line)) {
                        activeDiagRecorder?.invoke(line.take(180))
                    }
                    sink.onLog(LogLevel.WARN, "[rtc-native] $line")
                }

                Logging.Severity.LS_INFO -> {
                    if (verboseNativeLogging &&
                        nativeInfoCount.get() < 120 &&
                        (relevantNativeLogRegex.containsMatchIn(tag) || relevantNativeLogRegex.containsMatchIn(cleanMsg))
                    ) {
                        nativeInfoCount.incrementAndGet()
                        sink.onLog(LogLevel.INFO, "[rtc-native] $tag: $cleanMsg")
                    }
                }

                else -> Unit
            }
        }

        private fun ensureFactoryInitialized(appContext: Context) {
            if (sharedFactory != null) return
            synchronized(factoryLock) {
                if (sharedFactory != null) return
                if (!factoryInitialized) {
                    val initOptions = PeerConnectionFactory.InitializationOptions.builder(appContext)
                        .setEnableInternalTracer(false)
                        .setInjectableLogger(nativeLoggable, Logging.Severity.LS_INFO)
                        .createInitializationOptions()
                    PeerConnectionFactory.initialize(initOptions)
                    factoryInitialized = true
                }
                sharedFactory = PeerConnectionFactory.builder()
                    .createPeerConnectionFactory()
            }
        }
    }
}
