package com.example.vpn

import com.example.xproto.LogEntry
import com.example.xproto.LogLevel
import com.example.xproto.TcpProbeState
import com.example.xproto.TunnelStage
import com.example.xproto.TunnelState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-process reactive bridge between ToDusVpnService and XProtoViewModel.
 */
object TunnelRuntimeBus {
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _logs = MutableSharedFlow<LogEntry>(extraBufferCapacity = 64)
    val logs: SharedFlow<LogEntry> = _logs.asSharedFlow()

    private val _signals = MutableSharedFlow<Triple<Boolean, String, String>>(extraBufferCapacity = 32)
    val signals: SharedFlow<Triple<Boolean, String, String>> = _signals.asSharedFlow()

    @Volatile
    var activeBridge: TunPacketBridge? = null

    fun updateState(transform: (TunnelState) -> TunnelState) {
        _state.update(transform)
    }

    fun emitLog(level: LogLevel, message: String) {
        _logs.tryEmit(LogEntry(level = level, message = message))
    }

    fun emitSignal(incoming: Boolean, peerJid: String, body: String) {
        _signals.tryEmit(Triple(incoming, peerJid, body))
    }

    fun appendTrafficSample(sample: TrafficSample) {
        _state.update { cur ->
            cur.copy(
                trafficHistory = TrafficTelemetry.appendSample(cur.trafficHistory, sample),
            )
        }
    }

    fun clearTrafficHistory() {
        _state.update { cur ->
            cur.copy(trafficHistory = emptyList())
        }
    }

    fun resetToIdle(detail: String = "Túnel desconectado.") {
        activeBridge = null
        val previousHistory = _state.value.trafficHistory
        _state.value = TunnelState(
            stage = TunnelStage.IDLE,
            statusDetail = detail,
            trafficHistory = previousHistory,
        )
    }

    fun setError(message: String) {
        activeBridge = null
        _state.update {
            it.copy(
                stage = TunnelStage.ERROR,
                statusDetail = message,
                errorMessage = message,
                dataChannelState = "closed",
                activeStreams = 0,
                probe = TcpProbeState(),
            )
        }
    }
}
