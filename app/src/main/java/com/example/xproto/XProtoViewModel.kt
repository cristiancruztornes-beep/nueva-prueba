package com.example.xproto

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.vpn.ToDusVpnService
import com.example.vpn.TunnelFrameType
import com.example.vpn.TunnelRuntimeBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class XProtoViewModel(application: Application) : AndroidViewModel(application), TodusXmppListener {

    private val prefs = application.getSharedPreferences("xproto_settings", Context.MODE_PRIVATE)
    private val authClient = TodusAuthClient()
    private val xmppClient = TodusXmppClient(this)

    private val _uiState = MutableStateFlow(
        XProtoUiState(
            config = loadSavedConfig(),
            tunnelConfig = loadSavedTunnelConfig(),
            tunnelState = TunnelRuntimeBus.state.value,
        ),
    )
    val uiState: StateFlow<XProtoUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        appendLog(LogLevel.INFO, "XProto listo. Servidor por defecto: ${XProtoDefaults.HOST}:${XProtoDefaults.PORT}")
        val savedPhone = _uiState.value.config.cleanPhone
        if (savedPhone.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    iqToInput = "$savedPhone@${it.config.host}",
                    toJidInput = if (it.toJidInput.isEmpty()) "$savedPhone@${it.config.host}" else it.toJidInput,
                )
            }
        }

        // Collect live VPN service state, logs, and signaling previews
        viewModelScope.launch {
            TunnelRuntimeBus.state.collect { tState ->
                _uiState.update { it.copy(tunnelState = tState) }
            }
        }
        viewModelScope.launch {
            TunnelRuntimeBus.logs.collect { entry ->
                _uiState.update { state ->
                    state.copy(logs = (state.logs + entry).takeLast(400))
                }
            }
        }
        viewModelScope.launch {
            TunnelRuntimeBus.signals.collect { (incoming, peerJid, body) ->
                val msg = ChatMessage(
                    stanzaId = XProtoCodec.randomId(10),
                    incoming = incoming,
                    peerJid = peerJid,
                    body = body,
                    rawXml = "<m ${if (incoming) "f" else "o"}='$peerJid'><b>${XProtoCodec.xmlEscape(body)}</b></m>",
                )
                _uiState.update { state ->
                    state.copy(messages = (state.messages + msg).takeLast(200))
                }
            }
        }
    }

    private fun loadSavedConfig(): XProtoConfig = XProtoConfig(
        phone = prefs.getString("phone", "") ?: "",
        host = prefs.getString("host", XProtoDefaults.HOST) ?: XProtoDefaults.HOST,
        port = prefs.getInt("port", XProtoDefaults.PORT),
        authUrl = prefs.getString("auth_url", XProtoDefaults.AUTH_URL) ?: XProtoDefaults.AUTH_URL,
        resSuffix = prefs.getString("res_suffix", XProtoDefaults.DEFAULT_RES_SUFFIX)
            ?: XProtoDefaults.DEFAULT_RES_SUFFIX,
        userAgent = prefs.getString("user_agent", XProtoDefaults.USER_AGENT) ?: XProtoDefaults.USER_AGENT,
        verifyTls = prefs.getBoolean("verify_tls", false),
        timeoutSec = prefs.getInt("timeout_sec", XProtoDefaults.DEFAULT_TIMEOUT_SEC),
        keepAliveEnabled = prefs.getBoolean("keep_alive", true),
    )

    private fun loadSavedTunnelConfig(): TunnelConfig = TunnelConfig(
        serverPhone = prefs.getString("rtc_server_phone", "") ?: "",
        dnsServer = prefs.getString("dns_server", XProtoDefaults.DEFAULT_DNS) ?: XProtoDefaults.DEFAULT_DNS,
        signalTimeoutSec = prefs.getInt("signal_timeout_sec", XProtoDefaults.DEFAULT_SIGNAL_TIMEOUT_SEC),
        autoPingEnabled = prefs.getBoolean("auto_ping", true),
        probeTarget = prefs.getString("probe_target", XProtoDefaults.DEFAULT_PROBE_TARGET)
            ?: XProtoDefaults.DEFAULT_PROBE_TARGET,
        maxChunkBytes = prefs.getInt("max_chunk_bytes", TunnelFrameType.MAX_CHUNK),
    )

    private fun persistNonSensitiveConfig(config: XProtoConfig) {
        prefs.edit()
            .putString("phone", config.phone.trim())
            .putString("host", config.host.trim().ifEmpty { XProtoDefaults.HOST })
            .putInt("port", config.port.coerceIn(1, 65535))
            .putString("auth_url", config.authUrl.trim().ifEmpty { XProtoDefaults.AUTH_URL })
            .putString("res_suffix", config.resSuffix)
            .putString("user_agent", config.userAgent.ifBlank { XProtoDefaults.USER_AGENT })
            .putBoolean("verify_tls", config.verifyTls)
            .putInt("timeout_sec", config.timeoutSec.coerceIn(5, 60))
            .putBoolean("keep_alive", config.keepAliveEnabled)
            .apply()
    }

    private fun persistTunnelConfig(tunnelConfig: TunnelConfig) {
        prefs.edit()
            .putString("rtc_server_phone", tunnelConfig.serverPhone.trim())
            .putString("dns_server", tunnelConfig.dnsServer.trim().ifEmpty { XProtoDefaults.DEFAULT_DNS })
            .putInt("signal_timeout_sec", tunnelConfig.signalTimeoutSec.coerceIn(10, 90))
            .putBoolean("auto_ping", tunnelConfig.autoPingEnabled)
            .putString("probe_target", tunnelConfig.probeTarget.trim().ifEmpty { XProtoDefaults.DEFAULT_PROBE_TARGET })
            .putInt("max_chunk_bytes", tunnelConfig.maxChunkBytes.coerceIn(1024, 65535))
            .apply()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { state ->
            state.copy(
                activeTab = tab,
                unreadMessagesCount = if (tab == AppTab.MESSAGES) 0 else state.unreadMessagesCount,
            )
        }
    }

    fun updateConfig(transform: (XProtoConfig) -> XProtoConfig) {
        _uiState.update { current ->
            val updated = transform(current.config)
            persistNonSensitiveConfig(updated)
            val jwtInfo = if (updated.jwt != current.config.jwt) {
                if (updated.jwt.isBlank()) null else XProtoCodec.decodeJwtInfo(updated.jwt)
            } else {
                current.jwtInfo
            }
            val defaultDomain = "${updated.cleanPhone}@${updated.host.trim()}"
            val iqTo = if (current.iqToInput.isBlank() && updated.cleanPhone.isNotBlank()) {
                defaultDomain
            } else {
                current.iqToInput
            }
            current.copy(
                config = updated,
                jwtInfo = jwtInfo,
                iqToInput = iqTo,
            )
        }
    }

    fun updateTunnelConfig(transform: (TunnelConfig) -> TunnelConfig) {
        _uiState.update { current ->
            val updated = transform(current.tunnelConfig)
            persistTunnelConfig(updated)
            current.copy(tunnelConfig = updated)
        }
    }

    fun fillTestSecretA32() {
        updateConfig { it.copy(secret = XProtoDefaults.TEST_SECRET_A32) }
        appendLog(LogLevel.INFO, "Secreto de prueba 'a'*32 cargado (como en xproto.py __main__)")
    }

    fun generateRandomSecret() {
        val secret = XProtoCodec.randomSecret(32)
        updateConfig { it.copy(secret = secret) }
        appendLog(LogLevel.INFO, "Secreto aleatorio de 32 caracteres generado")
        _events.tryEmit("Secreto de 32 caracteres generado")
    }

    fun startVpnTunnel() {
        val state = _uiState.value
        val cfg = state.config
        val tCfg = state.tunnelConfig

        if (cfg.cleanPhone.isBlank()) {
            _events.tryEmit("Ingresa tu número de teléfono cliente (8 o 10 dígitos).")
            return
        }
        if (tCfg.cleanServerPhone.isBlank()) {
            _events.tryEmit("Falta el número del servidor (rtc_server_phone).")
            return
        }

        // Ensure a secret exists if JWT is blank
        val effectiveConfig = if (cfg.jwt.isBlank() && cfg.secret.isBlank()) {
            val generated = XProtoCodec.randomSecret(32)
            updateConfig { it.copy(secret = generated) }
            cfg.copy(secret = generated)
        } else {
            cfg
        }

        val app = getApplication<Application>()
        val intent = ToDusVpnService.createStartIntent(app, effectiveConfig, tCfg)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent)
        } else {
            app.startService(intent)
        }
        _events.tryEmit("Iniciando túnel rtcvpn…")
    }

    fun stopVpnTunnel() {
        val app = getApplication<Application>()
        app.startService(ToDusVpnService.createStopIntent(app))
        _events.tryEmit("Desconectando túnel…")
    }

    fun sendTunnelPing() {
        val bridge = TunnelRuntimeBus.activeBridge
        if (bridge == null) {
            _events.tryEmit("El túnel no está activo.")
            return
        }
        val ok = bridge.sendPing()
        if (ok) {
            appendLog(LogLevel.TX, "[dc] PING (tipo 5) enviado")
        } else {
            _events.tryEmit("DataChannel no abierto.")
        }
    }

    fun clearTrafficHistory() {
        TunnelRuntimeBus.clearTrafficHistory()
        _events.tryEmit("Historial de tráfico reiniciado")
    }

    fun runTcpProbe() {
        val bridge = TunnelRuntimeBus.activeBridge
        val target = _uiState.value.tunnelConfig.probeTarget.trim()
        if (bridge == null) {
            _events.tryEmit("Conecta el túnel VPN primero.")
            return
        }
        if (target.isBlank()) {
            _events.tryEmit("Ingresa host:puerto para la prueba.")
            return
        }
        viewModelScope.launch {
            TunnelRuntimeBus.updateState {
                it.copy(
                    probe = TcpProbeState(
                        inProgress = true,
                        target = target,
                        status = "Abriendo $target…",
                        output = null,
                        success = null,
                    ),
                )
            }
            val result = withContext(Dispatchers.IO) { bridge.probeTcp(target) }
            result.fold(
                onSuccess = { output ->
                    TunnelRuntimeBus.updateState {
                        it.copy(
                            probe = TcpProbeState(
                                inProgress = false,
                                target = target,
                                status = "OPEN_OK",
                                output = output,
                                success = true,
                            ),
                        )
                    }
                    appendLog(LogLevel.INFO, "[probe] OK $target")
                },
                onFailure = { err ->
                    TunnelRuntimeBus.updateState {
                        it.copy(
                            probe = TcpProbeState(
                                inProgress = false,
                                target = target,
                                status = "Error",
                                output = err.message ?: "Error al abrir stream TCP",
                                success = false,
                            ),
                        )
                    }
                    appendLog(LogLevel.WARN, "[probe] FAIL $target: ${err.message}")
                },
            )
        }
    }

    fun fetchJwt() {
        val cfg = _uiState.value.config
        if (_uiState.value.isFetchingJwt) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingJwt = true,
                    lastAuthStatus = null,
                    connectionState = if (!it.isConnected) ConnectionState.FetchingJwt else it.connectionState,
                )
            }
            val bodyLen = XProtoCodec.buildAuthBody(cfg.cleanPhone, cfg.secret).size
            appendLog(LogLevel.AUTH, "POST ${cfg.authUrl} (protobuf $bodyLen bytes, phone=${cfg.cleanPhone})")

            try {
                val res = authClient.fetchAuthToken(
                    phone = cfg.cleanPhone,
                    secret = cfg.secret,
                    authUrl = cfg.authUrl,
                    userAgent = cfg.userAgent,
                )
                val info = XProtoCodec.decodeJwtInfo(res.jwt)
                _uiState.update {
                    it.copy(
                        isFetchingJwt = false,
                        config = it.config.copy(jwt = res.jwt),
                        jwtInfo = info,
                        lastAuthStatus = "HTTP ${res.httpCode} · JWT ${res.jwt.length} chars · resp ${res.responseSize} B",
                        connectionState = if (it.connectionState is ConnectionState.FetchingJwt) {
                            ConnectionState.Disconnected
                        } else {
                            it.connectionState
                        },
                    )
                }
                appendLog(LogLevel.AUTH, "JWT recibido (len=${res.jwt.length}, HTTP ${res.httpCode})")
                _events.tryEmit("JWT obtenido (${res.jwt.length} caracteres)")
            } catch (e: Exception) {
                val msg = e.message ?: "Error al obtener JWT"
                _uiState.update {
                    it.copy(
                        isFetchingJwt = false,
                        lastAuthStatus = "Error: $msg",
                        connectionState = if (it.connectionState is ConnectionState.FetchingJwt) {
                            ConnectionState.Error(msg)
                        } else {
                            it.connectionState
                        },
                    )
                }
                appendLog(LogLevel.ERROR, "Auth falló: $msg")
                _events.tryEmit("Error Auth: $msg")
            }
        }
    }

    fun connectXmpp() {
        val cfg = _uiState.value.config
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            try {
                xmppClient.connect(cfg)
                val selfBase = "${cfg.cleanPhone}@${cfg.host.trim()}"
                _uiState.update {
                    it.copy(
                        iqToInput = it.iqToInput.ifBlank { selfBase },
                        toJidInput = it.toJidInput.ifBlank { selfBase },
                    )
                }
                _events.tryEmit("Conectado a ${cfg.host}:${cfg.port}")
            } catch (e: Exception) {
                _events.tryEmit("Error XMPP: ${e.message ?: "fallo de conexión"}")
            }
        }
    }

    fun authAndConnect() {
        val cfg = _uiState.value.config
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingJwt = true,
                    lastAuthStatus = null,
                    connectionState = ConnectionState.FetchingJwt,
                )
            }
            appendLog(LogLevel.AUTH, "Flujo completo: auth_token -> TodusXmpp.connect()")
            try {
                val res = authClient.fetchAuthToken(
                    phone = cfg.cleanPhone,
                    secret = cfg.secret,
                    authUrl = cfg.authUrl,
                    userAgent = cfg.userAgent,
                )
                val updatedCfg = cfg.copy(jwt = res.jwt)
                val info = XProtoCodec.decodeJwtInfo(res.jwt)
                _uiState.update {
                    it.copy(
                        isFetchingJwt = false,
                        config = updatedCfg,
                        jwtInfo = info,
                        lastAuthStatus = "HTTP ${res.httpCode} · JWT ${res.jwt.length} chars",
                    )
                }
                appendLog(LogLevel.AUTH, "JWT listo (len=${res.jwt.length}). Iniciando XMPP…")
                xmppClient.connect(updatedCfg)
                val selfBase = "${updatedCfg.cleanPhone}@${updatedCfg.host.trim()}"
                _uiState.update {
                    it.copy(
                        iqToInput = it.iqToInput.ifBlank { selfBase },
                        toJidInput = it.toJidInput.ifBlank { selfBase },
                    )
                }
                _events.tryEmit("Auth y XMPP conectados")
            } catch (e: Exception) {
                val msg = e.message ?: "Error en flujo de conexión"
                _uiState.update {
                    it.copy(
                        isFetchingJwt = false,
                        lastAuthStatus = "Error: $msg",
                        connectionState = ConnectionState.Error(msg),
                    )
                }
                appendLog(LogLevel.ERROR, "Auth + Conectar falló: $msg")
                _events.tryEmit(msg)
            }
        }
    }

    fun disconnect() {
        xmppClient.disconnect(emitState = true)
    }

    fun sendPing() {
        viewModelScope.launch {
            try {
                xmppClient.sendPing()
                _events.tryEmit("Ping <p/> enviado")
            } catch (e: Exception) {
                _events.tryEmit(e.message ?: "No conectado")
            }
        }
    }

    fun updateToJid(value: String) {
        _uiState.update { it.copy(toJidInput = value) }
    }

    fun updateMessageInput(value: String) {
        _uiState.update { it.copy(messageInput = value) }
    }

    fun sendMessage() {
        val state = _uiState.value
        val toJid = state.toJidInput.trim()
        val body = state.messageInput
        if (toJid.isEmpty()) {
            _events.tryEmit("Ingresa el JID de destino.")
            return
        }
        if (body.isBlank()) return

        viewModelScope.launch {
            try {
                val (stanzaId, rawXml) = xmppClient.sendMessage(toJid, body)
                val message = ChatMessage(
                    stanzaId = stanzaId,
                    incoming = false,
                    peerJid = toJid,
                    body = body,
                    rawXml = rawXml,
                )
                _uiState.update { cur ->
                    val peers = (listOf(toJid) + cur.recentPeers).distinct().take(6)
                    cur.copy(
                        messageInput = "",
                        messages = cur.messages + message,
                        recentPeers = peers,
                    )
                }
            } catch (e: Exception) {
                appendLog(LogLevel.ERROR, "send_message falló: ${e.message}")
                _events.tryEmit(e.message ?: "Error al enviar mensaje")
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(messages = emptyList(), unreadMessagesCount = 0) }
    }

    fun updateIqTo(value: String) {
        _uiState.update { it.copy(iqToInput = value) }
    }

    fun updateIqType(value: String) {
        _uiState.update { it.copy(iqTypeInput = value) }
    }

    fun updateIqPayload(value: String) {
        _uiState.update { it.copy(iqPayloadInput = value) }
    }

    fun requestTurnCredentials() {
        if (_uiState.value.isRequestingTurn) return
        val cfg = _uiState.value.config
        val target = "${cfg.cleanPhone}@${cfg.host.trim()}"
        val timeoutMs = cfg.timeoutSec.coerceIn(5, 60) * 1000L

        viewModelScope.launch {
            _uiState.update { it.copy(isRequestingTurn = true) }
            val startedAt = System.currentTimeMillis()
            val placeholderId = XProtoCodec.randomId(10)
            try {
                appendLog(LogLevel.INFO, "Solicitando TURN credentials a $target…")
                val (meta, responseXml) = xmppClient.requestTurnCredentials(timeoutMs)
                val latency = System.currentTimeMillis() - meta.third
                val parsed = XProtoCodec.parseTurnCredentials(responseXml)
                val record = IqRecord(
                    stanzaId = meta.first,
                    mode = IqMode.SYNC,
                    type = "get",
                    to = target,
                    requestXml = meta.second,
                    responseXml = responseXml,
                    status = IqStatus.OK,
                    latencyMs = latency,
                )
                _uiState.update {
                    it.copy(
                        isRequestingTurn = false,
                        turnCredentials = parsed,
                        iqHistory = listOf(record) + it.iqHistory,
                    )
                }
                _events.tryEmit("TURN recibido en ${latency} ms")
            } catch (_: TimeoutCancellationException) {
                val record = IqRecord(
                    stanzaId = placeholderId,
                    mode = IqMode.SYNC,
                    type = "get",
                    to = target,
                    requestXml = XProtoCodec.buildIqStanza(placeholderId, "get", target, XProtoDefaults.TURN_QUERY_XML),
                    status = IqStatus.TIMEOUT,
                    latencyMs = System.currentTimeMillis() - startedAt,
                    errorMessage = "iq timeout",
                )
                _uiState.update {
                    it.copy(
                        isRequestingTurn = false,
                        iqHistory = listOf(record) + it.iqHistory,
                    )
                }
                appendLog(LogLevel.WARN, "TURN IQ timeout")
                _events.tryEmit("TURN IQ timeout")
            } catch (e: Exception) {
                val record = IqRecord(
                    stanzaId = placeholderId,
                    mode = IqMode.SYNC,
                    type = "get",
                    to = target,
                    requestXml = XProtoCodec.buildIqStanza(placeholderId, "get", target, XProtoDefaults.TURN_QUERY_XML),
                    status = IqStatus.ERROR,
                    latencyMs = System.currentTimeMillis() - startedAt,
                    errorMessage = e.message,
                )
                _uiState.update {
                    it.copy(
                        isRequestingTurn = false,
                        iqHistory = listOf(record) + it.iqHistory,
                    )
                }
                appendLog(LogLevel.ERROR, "TURN IQ error: ${e.message}")
                _events.tryEmit(e.message ?: "Error al solicitar TURN")
            }
        }
    }

    fun sendCustomIq(async: Boolean) {
        val state = _uiState.value
        val payload = state.iqPayloadInput.trim()
        if (payload.isEmpty()) {
            _events.tryEmit("Ingresa un payload XML.")
            return
        }
        val to = state.iqToInput.trim().ifEmpty { null }
        val type = state.iqTypeInput
        val timeoutMs = state.config.timeoutSec.coerceIn(5, 60) * 1000L

        if (async) {
            val (meta, deferred) = xmppClient.sendIqAsync(payload, to, type)
            val record = IqRecord(
                stanzaId = meta.first,
                mode = IqMode.ASYNC,
                type = type,
                to = to,
                requestXml = meta.second,
                status = IqStatus.PENDING,
            )
            _uiState.update { it.copy(iqHistory = listOf(record) + it.iqHistory) }
            viewModelScope.launch {
                try {
                    val response = kotlinx.coroutines.withTimeout(timeoutMs) {
                        deferred.await()
                    }
                    val latency = System.currentTimeMillis() - meta.third
                    updateIqRecord(record.id) {
                        it.copy(
                            responseXml = response,
                            status = IqStatus.OK,
                            latencyMs = latency,
                        )
                    }
                } catch (_: TimeoutCancellationException) {
                    updateIqRecord(record.id) {
                        it.copy(
                            status = IqStatus.TIMEOUT,
                            latencyMs = System.currentTimeMillis() - meta.third,
                            errorMessage = "iq timeout",
                        )
                    }
                } catch (e: Exception) {
                    updateIqRecord(record.id) {
                        it.copy(
                            status = IqStatus.ERROR,
                            latencyMs = System.currentTimeMillis() - meta.third,
                            errorMessage = e.message,
                        )
                    }
                }
            }
        } else {
            viewModelScope.launch {
                val startedAt = System.currentTimeMillis()
                val placeholderId = XProtoCodec.randomId(10)
                try {
                    val (meta, response) = xmppClient.sendIq(payload, to, type, timeoutMs)
                    val record = IqRecord(
                        stanzaId = meta.first,
                        mode = IqMode.SYNC,
                        type = type,
                        to = to,
                        requestXml = meta.second,
                        responseXml = response,
                        status = IqStatus.OK,
                        latencyMs = System.currentTimeMillis() - meta.third,
                    )
                    _uiState.update { it.copy(iqHistory = listOf(record) + it.iqHistory) }
                } catch (_: TimeoutCancellationException) {
                    val record = IqRecord(
                        stanzaId = placeholderId,
                        mode = IqMode.SYNC,
                        type = type,
                        to = to,
                        requestXml = XProtoCodec.buildIqStanza(placeholderId, type, to, payload),
                        status = IqStatus.TIMEOUT,
                        latencyMs = System.currentTimeMillis() - startedAt,
                        errorMessage = "iq timeout",
                    )
                    _uiState.update { it.copy(iqHistory = listOf(record) + it.iqHistory) }
                    _events.tryEmit("IQ sync timeout")
                } catch (e: Exception) {
                    val record = IqRecord(
                        stanzaId = placeholderId,
                        mode = IqMode.SYNC,
                        type = type,
                        to = to,
                        requestXml = XProtoCodec.buildIqStanza(placeholderId, type, to, payload),
                        status = IqStatus.ERROR,
                        latencyMs = System.currentTimeMillis() - startedAt,
                        errorMessage = e.message,
                    )
                    _uiState.update { it.copy(iqHistory = listOf(record) + it.iqHistory) }
                    _events.tryEmit(e.message ?: "Error IQ")
                }
            }
        }
    }

    private fun updateIqRecord(id: String, transform: (IqRecord) -> IqRecord) {
        _uiState.update { state ->
            state.copy(
                iqHistory = state.iqHistory.map { rec ->
                    if (rec.id == id) transform(rec) else rec
                },
            )
        }
    }

    fun clearIqHistory() {
        _uiState.update { it.copy(iqHistory = emptyList()) }
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun clearInbox() {
        _uiState.update { it.copy(inbox = emptyList()) }
    }

    fun notifyCopied() {
        _events.tryEmit("Copiado al portapapeles")
    }

    private fun appendLog(level: LogLevel, message: String) {
        val entry = LogEntry(level = level, message = message)
        _uiState.update { state ->
            val updated = (state.logs + entry).takeLast(400)
            state.copy(logs = updated)
        }
    }

    // ---------- TodusXmppListener ----------
    override fun onStateChanged(state: ConnectionState) {
        _uiState.update { it.copy(connectionState = state) }
    }

    override fun onLog(level: LogLevel, message: String) {
        appendLog(level, message)
    }

    override fun onStanzaInbox(item: StanzaItem) {
        _uiState.update { state ->
            val updated = (listOf(item) + state.inbox).take(250)
            state.copy(inbox = updated)
        }
    }

    override fun onMessageReceived(body: String, fromJid: String, rawXml: String, stanzaId: String) {
        val msg = ChatMessage(
            stanzaId = stanzaId,
            incoming = true,
            peerJid = fromJid.ifBlank { "desconocido" },
            body = body,
            rawXml = rawXml,
        )
        _uiState.update { state ->
            val peers = if (fromJid.isNotBlank()) {
                (listOf(fromJid) + state.recentPeers).distinct().take(6)
            } else {
                state.recentPeers
            }
            val unread = if (state.activeTab == AppTab.MESSAGES) 0 else state.unreadMessagesCount + 1
            state.copy(
                messages = state.messages + msg,
                recentPeers = peers,
                unreadMessagesCount = unread,
                toJidInput = state.toJidInput.ifBlank { fromJid },
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        xmppClient.disconnect(emitState = false)
    }
}
