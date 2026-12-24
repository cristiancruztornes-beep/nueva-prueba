package com.example.xproto

import java.util.UUID

object XProtoDefaults {
    const val HOST = "im.todus.cu"
    const val PORT = 1756
    const val AUTH_URL = "https://auth.todus.cu/v2/auth/token"
    const val USER_AGENT = "ToDus 2.1.1"
    const val DEFAULT_RES_SUFFIX = "_Android"
    const val SERVER_RES_SUFFIX = "_Server"
    const val DEFAULT_TIMEOUT_SEC = 15
    const val AUTH_TIMEOUT_SEC = 25
    const val TURN_QUERY_XML = "<query xmlns='todus:turn:cred'/>"
    const val DEFAULT_DNS = "1.1.1.1"
    const val DEFAULT_SIGNAL_TIMEOUT_SEC = 25
    const val DEFAULT_PROBE_TARGET = "api.ipify.org:80"
    val TEST_SECRET_A32: String = "a".repeat(32)
}

data class XProtoConfig(
    val phone: String = "",
    val secret: String = "",
    val jwt: String = "",
    val host: String = XProtoDefaults.HOST,
    val port: Int = XProtoDefaults.PORT,
    val authUrl: String = XProtoDefaults.AUTH_URL,
    val resSuffix: String = XProtoDefaults.DEFAULT_RES_SUFFIX,
    val userAgent: String = XProtoDefaults.USER_AGENT,
    val verifyTls: Boolean = false,
    val timeoutSec: Int = XProtoDefaults.DEFAULT_TIMEOUT_SEC,
    val keepAliveEnabled: Boolean = true,
) {
    val cleanPhone: String get() = XProtoCodec.normalizeTodusPhone(phone)
    val resource: String get() = XProtoCodec.computeResource(cleanPhone, resSuffix)
    val fullJid: String get() = XProtoCodec.computeFullJid(cleanPhone, host.trim(), resSuffix)
}

data class TurnConfig(
    val uris: List<String>,
    val username: String,
    val password: String,
    val ttl: Int? = null,
)

data class AcceptSignal(
    val serverPhone: String,
    val serverJid: String,
    val turn: TurnConfig,
)

data class TunnelConfig(
    val serverPhone: String = "",
    val dnsServer: String = XProtoDefaults.DEFAULT_DNS,
    val signalTimeoutSec: Int = XProtoDefaults.DEFAULT_SIGNAL_TIMEOUT_SEC,
    val autoPingEnabled: Boolean = true,
    val probeTarget: String = XProtoDefaults.DEFAULT_PROBE_TARGET,
    val maxChunkBytes: Int = 16384,
) {
    val cleanServerPhone: String get() = XProtoCodec.normalizeTodusPhone(serverPhone)
}

enum class TunnelStage(val label: String, val stepIndex: Int) {
    IDLE("Inactivo", 0),
    AUTH("Auth JWT", 1),
    XMPP_CONNECTING("XMPP TLS", 2),
    CALLING("CALL / ACCEPT", 3),
    NEGOTIATING_RTC("OFFER / ANSWER", 4),
    OPENING_DC("DataChannel", 5),
    ACTIVE("VPN Activa", 6),
    ERROR("Error", -1),
}

data class TcpProbeState(
    val inProgress: Boolean = false,
    val target: String = "",
    val status: String? = null,
    val output: String? = null,
    val success: Boolean? = null,
)

data class TunnelState(
    val stage: TunnelStage = TunnelStage.IDLE,
    val statusDetail: String = "Listo para conectar al servidor rtcvpn.",
    val serverJid: String = "",
    val turnUris: List<String> = emptyList(),
    val dataChannelState: String = "closed",
    val bytesTx: Long = 0L,
    val bytesRx: Long = 0L,
    val activeStreams: Int = 0,
    val lastPongRttMs: Long? = null,
    val connectedAtMs: Long? = null,
    val errorMessage: String? = null,
    val probe: TcpProbeState = TcpProbeState(),
    val trafficHistory: List<com.example.vpn.TrafficSample> = emptyList(),
) {
    val isActive: Boolean get() = stage == TunnelStage.ACTIVE
    val isBusy: Boolean
        get() = stage in setOf(
            TunnelStage.AUTH,
            TunnelStage.XMPP_CONNECTING,
            TunnelStage.CALLING,
            TunnelStage.NEGOTIATING_RTC,
            TunnelStage.OPENING_DC,
        )
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object FetchingJwt : ConnectionState
    data object ConnectingTls : ConnectionState
    data object Authenticating : ConnectionState
    data object Binding : ConnectionState
    data class Connected(val fullJid: String, val connectedAtMs: Long) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

enum class LogLevel(val badge: String) {
    INFO("INFO"),
    AUTH("AUTH"),
    TLS("TLS"),
    TX("TX"),
    RX("RX"),
    WARN("WARN"),
    ERROR("ERR"),
}

data class LogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val message: String,
)

enum class StanzaKind(val tag: String) {
    IQ("iq"),
    MESSAGE("m"),
    PRESENCE("presence"),
}

data class StanzaItem(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val kind: StanzaKind,
    val xml: String,
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val stanzaId: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val incoming: Boolean,
    val peerJid: String,
    val body: String,
    val rawXml: String,
)

enum class IqMode(val label: String) {
    SYNC("Sync (iq)"),
    ASYNC("Async (iq_send)"),
}

enum class IqStatus(val label: String) {
    PENDING("Pendiente"),
    OK("OK"),
    TIMEOUT("Timeout"),
    ERROR("Error"),
}

data class IqRecord(
    val id: String = UUID.randomUUID().toString(),
    val stanzaId: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val mode: IqMode,
    val type: String,
    val to: String?,
    val requestXml: String,
    val responseXml: String? = null,
    val status: IqStatus = IqStatus.PENDING,
    val latencyMs: Long? = null,
    val errorMessage: String? = null,
)

data class TurnCredentials(
    val rawXml: String,
    val fields: List<Pair<String, String>>,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val decodedJson: String? = null,
    val parsedTurn: TurnConfig? = null,
)

data class JwtInfo(
    val raw: String,
    val headerJson: String,
    val payloadJson: String,
    val length: Int = raw.length,
)

enum class AppTab(val route: String) {
    TUNNEL("tunnel"),
    CONNECTION("connection"),
    MESSAGES("messages"),
    IQ_TURN("iq_turn"),
    LOGS("logs"),
}

data class XProtoUiState(
    val config: XProtoConfig = XProtoConfig(),
    val tunnelConfig: TunnelConfig = TunnelConfig(),
    val tunnelState: TunnelState = TunnelState(),
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val jwtInfo: JwtInfo? = null,
    val lastAuthStatus: String? = null,
    val isFetchingJwt: Boolean = false,
    val toJidInput: String = "",
    val messageInput: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val unreadMessagesCount: Int = 0,
    val iqToInput: String = "",
    val iqTypeInput: String = "get",
    val iqPayloadInput: String = XProtoDefaults.TURN_QUERY_XML,
    val isRequestingTurn: Boolean = false,
    val turnCredentials: TurnCredentials? = null,
    val iqHistory: List<IqRecord> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val inbox: List<StanzaItem> = emptyList(),
    val recentPeers: List<String> = emptyList(),
    val activeTab: AppTab = AppTab.TUNNEL,
) {
    val isConnected: Boolean get() = connectionState is ConnectionState.Connected
    val isBusy: Boolean
        get() = connectionState is ConnectionState.FetchingJwt ||
            connectionState is ConnectionState.ConnectingTls ||
            connectionState is ConnectionState.Authenticating ||
            connectionState is ConnectionState.Binding
}
