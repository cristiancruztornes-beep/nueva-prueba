package com.example.vpn

import android.content.Context
import com.example.xproto.LogLevel
import com.example.xproto.TurnConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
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
 * - Relay-only ICE transport using TURN creds from ACCEPT:{turn:...}
 * - Ordered DataChannel labeled "todus-vpn"
 */
class WebRtcTunnelClient(
    private val context: Context,
    private val listener: WebRtcTunnelListener,
) {
    private val lock = Any()
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null

    val isDataChannelOpen: Boolean
        get() = dataChannel?.state() == DataChannel.State.OPEN

    suspend fun createPeerAndOffer(
        turn: TurnConfig,
        iceGatherTimeoutMs: Long = 10_000L,
    ): String {
        close()
        ensureFactoryInitialized(context.applicationContext)

        val factory = sharedFactory ?: throw IllegalStateException("No se pudo inicializar PeerConnectionFactory")

        val iceServers = listOf(
            PeerConnection.IceServer.builder(turn.uris)
                .setUsername(turn.username)
                .setPassword(turn.password)
                .createIceServer(),
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            iceTransportsType = PeerConnection.IceTransportsType.RELAY
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }

        val gatheringDone = CompletableDeferred<Unit>()
        val sawRelayCandidate = AtomicBoolean(false)

        val pcObserver = object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState) {
                listener.onLog(LogLevel.INFO, "[rtc] signaling=$newState")
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                listener.onLog(LogLevel.INFO, "[rtc] iceConnectionState=$newState")
                listener.onIceConnectionStateChanged(newState)
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {
                listener.onLog(LogLevel.INFO, "[rtc] iceGatheringState=$newState")
                if (newState == PeerConnection.IceGatheringState.COMPLETE) {
                    gatheringDone.complete(Unit)
                }
            }

            override fun onIceCandidate(candidate: IceCandidate) {
                val isRelay = candidate.sdp.contains(" typ relay ")
                if (isRelay) {
                    sawRelayCandidate.set(true)
                    listener.onLog(LogLevel.INFO, "[rtc] candidato relay encontrado: ${candidate.sdp.take(70)}…")
                }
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

        // Create Offer
        val offerSdp = createOfferAsync(pc)
        setLocalDescriptionAsync(pc, offerSdp)

        // Wait for ICE relay gathering completion (or timeout)
        withTimeoutOrNull(iceGatherTimeoutMs) {
            gatheringDone.await()
        }

        val finalSdp = pc.localDescription?.description
            ?: throw IllegalStateException("localDescription SDP vacío")
        val (relayCount, otherCount) = SignalingCodec.countSdpCandidates(finalSdp)
        listener.onLog(
            LogLevel.INFO,
            "[rtc] OFFER listo (${finalSdp.length} chars, relay=$relayCount, otros=$otherCount, sawRelay=${sawRelayCandidate.get()})",
        )
        return finalSdp
    }

    suspend fun setRemoteAnswer(answerSdp: String) {
        val pc = synchronized(lock) { peerConnection }
            ?: throw IllegalStateException("PeerConnection no inicializado")
        val (relayCount, otherCount) = SignalingCodec.countSdpCandidates(answerSdp)
        listener.onLog(LogLevel.INFO, "[rtc] aplicando ANSWER (${answerSdp.length} chars, relay=$relayCount, otros=$otherCount)")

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
            SessionDescription(SessionDescription.Type.ANSWER, answerSdp),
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
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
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
