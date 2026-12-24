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
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

interface WebRtcTunnelListener {
    fun onLog(level: LogLevel, message: String)
    fun onDataChannelStateChanged(state: DataChannel.State)
    fun onDataChannelBinaryMessage(data: ByteArray)
    fun onIceConnectionStateChanged(state: PeerConnection.IceConnectionState)
}

/**
 * WebRTC client compatible with rtcvpn_server.py (aiortc):
 * - Relay-only ICE transport using TURN creds from ACCEPT:{turn:...} (UDP + TCP fallback)
 * - Ordered DataChannel labeled "todus-vpn"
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
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            presumeWritableWhenFullyRelayed = true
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
                    listener.onLog(LogLevel.INFO, "[rtc] candidato relay: ${candidate.sdp.take(96)}")
                } else {
                    listener.onLog(LogLevel.INFO, "[rtc] candidato ICE: ${candidate.sdp.take(80)}")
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
                    "[rtc] par seleccionado (${event.reason}): ${event.local.sdp.take(58)} <-> ${event.remote.sdp.take(58)}",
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

        // Create Offer and gather relay candidate(s)
        val offerSdp = createOfferAsync(pc)
        setLocalDescriptionAsync(pc, offerSdp)

        // Wait until either the first relay candidate arrives or gathering finishes,
        // then allow a short grace window for any secondary transport (e.g. UDP + TCP)
        withTimeoutOrNull(iceGatherTimeoutMs) {
            select<Unit> {
                firstRelayDeferred.onAwait { }
                gatheringDone.onAwait { }
            }
        }
        if (sawRelayCandidate.get() && !gatheringDone.isCompleted) {
            withTimeoutOrNull(1_500L) {
                gatheringDone.await()
            }
        }

        val rawLocalSdp = pc.localDescription?.description
            ?: throw IllegalStateException("localDescription SDP vacío")
        val finalSdp = SignalingCodec.normalizeSdpLineEndings(rawLocalSdp)
        val (relayCount, otherCount) = SignalingCodec.countSdpCandidates(finalSdp)
        listener.onLog(
            LogLevel.INFO,
            "[rtc] OFFER listo (${finalSdp.length} chars, relay=$relayCount, otros=$otherCount, sawRelay=${sawRelayCandidate.get()})",
        )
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

        private val factoryLock = Any()

        private fun ensureFactoryInitialized(appContext: Context) {
            if (sharedFactory != null) return
            synchronized(factoryLock) {
                if (sharedFactory != null) return
                if (!factoryInitialized) {
                    val initOptions = PeerConnectionFactory.InitializationOptions.builder(appContext)
                        .setEnableInternalTracer(false)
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
