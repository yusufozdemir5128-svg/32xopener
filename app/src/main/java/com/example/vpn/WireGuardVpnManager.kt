package com.example.vpn

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class WireGuardProfileInfo(
    val name: String,
    val endpoint: String,
    val addresses: String,
    val dnsServers: String
)

data class WireGuardUiState(
    val connectionState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val profile: WireGuardProfileInfo? = null,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val errorMessage: String? = null
)

class WireGuardVpnManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val vpnDir = File(appContext.filesDir, "wireguard").apply { mkdirs() }
    private val configFile = File(vpnDir, "active.conf")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val backend: Backend by lazy { GoBackend(appContext) }

    private val tunnel = object : Tunnel {
        override fun getName(): String = sanitizeTunnelName(prefs.getString(KEY_PROFILE_NAME, "xopener_wg"))

        override fun onStateChange(newState: Tunnel.State) {
            val mapped = when (newState) {
                Tunnel.State.UP -> VpnConnectionState.CONNECTED
                Tunnel.State.DOWN -> VpnConnectionState.DISCONNECTED
                Tunnel.State.TOGGLE -> _uiState.value.connectionState
            }
            _uiState.value = _uiState.value.copy(
                connectionState = mapped,
                rxBytes = if (mapped == VpnConnectionState.DISCONNECTED) 0L else _uiState.value.rxBytes,
                txBytes = if (mapped == VpnConnectionState.DISCONNECTED) 0L else _uiState.value.txBytes,
                errorMessage = null
            )
        }
    }

    private val _uiState = MutableStateFlow(WireGuardUiState(profile = loadSavedProfileInfo()))
    val uiState: StateFlow<WireGuardUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeConfig: Config? = loadSavedConfig()

    init {
        startStatsPoller()
    }

    private fun startStatsPoller() {
        scope.launch {
            while (isActive) {
                if (_uiState.value.connectionState == VpnConnectionState.CONNECTED) {
                    runCatching {
                        val stats = backend.getStatistics(tunnel)
                        _uiState.value = _uiState.value.copy(
                            rxBytes = stats.totalRx(),
                            txBytes = stats.totalTx()
                        )
                    }
                }
                delay(2000L)
            }
        }
    }

    fun prepareVpnIntent(): Intent? {
        return runCatching { GoBackend.VpnService.prepare(appContext) }.getOrNull()
    }

    suspend fun importConfigFromUri(uri: Uri): Result<WireGuardProfileInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = queryDisplayName(uri)
                ?.removeSuffix(".conf")
                ?.takeIf { it.isNotBlank() }
                ?: "WireGuard"

            val text = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream)).readText()
            } ?: error("Dosya okunamadı")

            val parsed = Config.parse(BufferedReader(text.reader()))
            // Disconnect existing tunnel before replacing configuration
            if (_uiState.value.connectionState == VpnConnectionState.CONNECTED) {
                runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeConfig) }
            }

            configFile.writeText(text)
            prefs.edit().putString(KEY_PROFILE_NAME, sanitizeTunnelName(rawName)).apply()
            activeConfig = parsed
            val info = extractSafeInfo(rawName, parsed)
            _uiState.value = WireGuardUiState(
                connectionState = VpnConnectionState.DISCONNECTED,
                profile = info
            )
            info
        }
    }

    fun removeProfile() {
        scope.launch {
            if (_uiState.value.connectionState == VpnConnectionState.CONNECTED) {
                runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeConfig) }
            }
            activeConfig = null
            runCatching { configFile.delete() }
            prefs.edit().remove(KEY_PROFILE_NAME).apply()
            _uiState.value = WireGuardUiState(
                connectionState = VpnConnectionState.DISCONNECTED,
                profile = null
            )
        }
    }

    fun connect(onError: (String) -> Unit) {
        val cfg = activeConfig ?: loadSavedConfig()?.also { activeConfig = it }
        if (cfg == null) {
            onError("Önce bir .conf dosyası içe aktarın")
            return
        }
        _uiState.value = _uiState.value.copy(
            connectionState = VpnConnectionState.CONNECTING,
            errorMessage = null
        )
        scope.launch {
            try {
                backend.setState(tunnel, Tunnel.State.UP, cfg)
                _uiState.value = _uiState.value.copy(
                    connectionState = VpnConnectionState.CONNECTED,
                    errorMessage = null
                )
            } catch (t: Throwable) {
                val msg = t.message?.take(120) ?: "Bağlanamadı"
                _uiState.value = _uiState.value.copy(
                    connectionState = VpnConnectionState.ERROR,
                    errorMessage = msg
                )
                withContext(Dispatchers.Main) { onError(msg) }
            }
        }
    }

    fun disconnect() {
        val cfg = activeConfig
        scope.launch {
            runCatching { backend.setState(tunnel, Tunnel.State.DOWN, cfg) }
            _uiState.value = _uiState.value.copy(
                connectionState = VpnConnectionState.DISCONNECTED,
                rxBytes = 0L,
                txBytes = 0L,
                errorMessage = null
            )
        }
    }

    fun shutdown() {
        runCatching {
            if (_uiState.value.connectionState == VpnConnectionState.CONNECTED) {
                scope.launch {
                    runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeConfig) }
                }
            }
        }
    }

    private fun loadSavedConfig(): Config? {
        if (!configFile.exists()) return null
        return runCatching {
            BufferedReader(configFile.reader()).use { Config.parse(it) }
        }.getOrNull()
    }

    private fun loadSavedProfileInfo(): WireGuardProfileInfo? {
        val cfg = loadSavedConfig() ?: return null
        val name = prefs.getString(KEY_PROFILE_NAME, "WireGuard") ?: "WireGuard"
        return extractSafeInfo(name, cfg)
    }

    // Extract display-safe metadata only — NEVER expose private key or preshared key
    private fun extractSafeInfo(displayName: String, cfg: Config): WireGuardProfileInfo {
        val peerEndpoint = cfg.peers.firstOrNull()?.endpoint?.map { it.toString() }?.orElse("—") ?: "—"
        val addrs = cfg.`interface`.addresses.joinToString(", ") { it.toString() }.ifBlank { "—" }
        val dns = cfg.`interface`.dnsServers.joinToString(", ") { it.hostAddress ?: it.toString() }.ifBlank { "—" }
        return WireGuardProfileInfo(
            name = displayName,
            endpoint = peerEndpoint,
            addresses = addrs,
            dnsServers = dns
        )
    }

    private fun sanitizeTunnelName(raw: String?): String {
        val cleaned = raw.orEmpty()
            .replace(Regex("[^a-zA-Z0-9_=-]"), "_")
            .take(15)
            .ifBlank { "xopener_wg" }
        return cleaned
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "xopener_wireguard_prefs"
        private const val KEY_PROFILE_NAME = "wg_profile_name"
    }
}
