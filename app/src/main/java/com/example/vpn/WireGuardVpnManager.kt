package com.example.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.service.quicksettings.TileService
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class WireGuardProfileInfo(
    val id: String,
    val name: String,
    val endpoint: String,
    val addresses: String,
    val dnsServers: String,
    val allowedIps: String = "0.0.0.0/0",
    val mtu: String = "—",
    val createdAt: Long = System.currentTimeMillis()
)

data class PendingVpnImport(
    val id: String,
    val rawConfigText: String,
    val suggestedName: String,
    val parsedInfo: WireGuardProfileInfo
)

data class WireGuardUiState(
    val connectionState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val desiredConnected: Boolean = false,
    val profiles: List<WireGuardProfileInfo> = emptyList(),
    val selectedProfileId: String? = null,
    val connectedProfileId: String? = null,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val errorMessage: String? = null
) {
    val activeProfile: WireGuardProfileInfo?
        get() = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()
    val isActiveOrDesired: Boolean
        get() = desiredConnected ||
            connectionState == VpnConnectionState.CONNECTED ||
            connectionState == VpnConnectionState.CONNECTING
}

class WireGuardVpnManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val vpnDir = File(appContext.filesDir, "wireguard").apply { mkdirs() }
    private val legacyConfigFile = File(vpnDir, "active.conf")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transitionMutex = Mutex()
    private val transitionGen = AtomicLong(0L)

    private val backend: Backend by lazy { GoBackend(appContext) }

    private val _manualToggleEpoch = MutableStateFlow(0L)
    val manualToggleEpoch: StateFlow<Long> = _manualToggleEpoch.asStateFlow()

    @Volatile
    private var desiredConnectedFlag: Boolean = false

    private val tunnel = object : Tunnel {
        override fun getName(): String {
            val selected = _uiState.value.activeProfile?.name ?: "xopener_wg"
            return sanitizeTunnelName(selected)
        }

        override fun onStateChange(newState: Tunnel.State) {
            val mapped = when (newState) {
                Tunnel.State.UP -> VpnConnectionState.CONNECTED
                Tunnel.State.DOWN -> VpnConnectionState.DISCONNECTED
                Tunnel.State.TOGGLE -> _uiState.value.connectionState
            }
            if (mapped == VpnConnectionState.CONNECTED && !desiredConnectedFlag) {
                // Keep desiredConnected true if system externally kept tunnel UP
                desiredConnectedFlag = true
            } else if (mapped == VpnConnectionState.DISCONNECTED && !transitionMutex.isLocked) {
                desiredConnectedFlag = false
            }
            _uiState.value = _uiState.value.copy(
                connectionState = mapped,
                desiredConnected = desiredConnectedFlag,
                connectedProfileId = if (mapped == VpnConnectionState.CONNECTED) {
                    _uiState.value.selectedProfileId
                } else if (mapped == VpnConnectionState.DISCONNECTED) {
                    null
                } else {
                    _uiState.value.connectedProfileId
                },
                rxBytes = if (mapped == VpnConnectionState.DISCONNECTED) 0L else _uiState.value.rxBytes,
                txBytes = if (mapped == VpnConnectionState.DISCONNECTED) 0L else _uiState.value.txBytes,
                errorMessage = null
            )
            requestTileRefresh()
        }
    }

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<WireGuardUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeRunningConfig: Config? = null

    init {
        startStatsPoller()
    }

    fun markManualToggle() {
        _manualToggleEpoch.value = _manualToggleEpoch.value + 1L
    }

    private fun requestTileRefresh() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                TileService.requestListeningState(
                    appContext,
                    ComponentName(appContext, XopenerVpnTileService::class.java)
                )
            }
        }
    }

    private fun loadInitialState(): WireGuardUiState {
        // Migrate legacy single active.conf into multi-profile store automatically if present
        val savedProfiles = loadPersistedProfiles().toMutableList()
        if (savedProfiles.isEmpty() && legacyConfigFile.exists()) {
            runCatching {
                val parsed = BufferedReader(legacyConfigFile.reader()).use { Config.parse(it) }
                val legacyName = prefs.getString(KEY_LEGACY_PROFILE_NAME, "WireGuard") ?: "WireGuard"
                val id = UUID.randomUUID().toString()
                legacyConfigFile.copyTo(profileFile(id), overwrite = true)
                val info = extractSafeInfo(id, legacyName, parsed)
                savedProfiles.add(info)
                persistProfiles(savedProfiles)
                prefs.edit().putString(KEY_SELECTED_PROFILE_ID, id).apply()
                runCatching { legacyConfigFile.delete() }
            }
        }
        val selectedId = prefs.getString(KEY_SELECTED_PROFILE_ID, null)
            ?.takeIf { id -> savedProfiles.any { it.id == id } }
            ?: savedProfiles.firstOrNull()?.id
        return WireGuardUiState(
            profiles = savedProfiles,
            selectedProfileId = selectedId
        )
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

    suspend fun parseConfigForImport(uri: Uri): Result<PendingVpnImport> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = queryDisplayName(uri)
                ?.removeSuffix(".conf")
                ?.takeIf { it.isNotBlank() }
                ?: "WireGuard"
            val text = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream)).readText()
            } ?: error("Dosya okunamadı")
            val parsed = Config.parse(BufferedReader(text.reader()))
            val id = UUID.randomUUID().toString()
            val info = extractSafeInfo(id, rawName, parsed)
            PendingVpnImport(
                id = id,
                rawConfigText = text,
                suggestedName = rawName,
                parsedInfo = info
            )
        }
    }

    fun saveImportedProfile(pending: PendingVpnImport, nickname: String): WireGuardProfileInfo {
        val cleanName = nickname.trim().take(48).ifBlank { pending.suggestedName }
        profileFile(pending.id).writeText(pending.rawConfigText)
        val info = pending.parsedInfo.copy(name = cleanName)
        val updated = _uiState.value.profiles + info
        persistProfiles(updated)
        prefs.edit().putString(KEY_SELECTED_PROFILE_ID, info.id).apply()
        _uiState.value = _uiState.value.copy(
            profiles = updated,
            selectedProfileId = info.id,
            errorMessage = null
        )
        return info
    }

    fun selectProfile(profileId: String) {
        val current = _uiState.value
        if (current.profiles.none { it.id == profileId }) return
        if (current.selectedProfileId == profileId) return
        prefs.edit().putString(KEY_SELECTED_PROFILE_ID, profileId).apply()
        // If switching while connected to another profile, disconnect cleanly so user can reconnect to the new one
        if (current.connectionState == VpnConnectionState.CONNECTED && current.connectedProfileId != profileId) {
            scope.launch {
                runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeRunningConfig) }
                activeRunningConfig = null
                _uiState.value = _uiState.value.copy(
                    connectionState = VpnConnectionState.DISCONNECTED,
                    selectedProfileId = profileId,
                    connectedProfileId = null,
                    rxBytes = 0L,
                    txBytes = 0L,
                    errorMessage = null
                )
            }
        } else {
            _uiState.value = current.copy(selectedProfileId = profileId, errorMessage = null)
        }
    }

    fun renameProfile(profileId: String, newNickname: String) {
        val clean = newNickname.trim().take(48)
        if (clean.isEmpty()) return
        val updated = _uiState.value.profiles.map {
            if (it.id == profileId) it.copy(name = clean) else it
        }
        persistProfiles(updated)
        _uiState.value = _uiState.value.copy(profiles = updated)
    }

    fun removeProfile(profileId: String) {
        scope.launch {
            val current = _uiState.value
            if (current.connectedProfileId == profileId && current.connectionState == VpnConnectionState.CONNECTED) {
                runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeRunningConfig) }
                activeRunningConfig = null
            }
            runCatching { profileFile(profileId).delete() }
            val updated = _uiState.value.profiles.filterNot { it.id == profileId }
            persistProfiles(updated)
            val nextSelected = if (_uiState.value.selectedProfileId == profileId) {
                updated.firstOrNull()?.id
            } else {
                _uiState.value.selectedProfileId
            }
            prefs.edit().apply {
                if (nextSelected != null) putString(KEY_SELECTED_PROFILE_ID, nextSelected)
                else remove(KEY_SELECTED_PROFILE_ID)
            }.apply()
            _uiState.value = _uiState.value.copy(
                connectionState = if (_uiState.value.connectedProfileId == profileId) {
                    VpnConnectionState.DISCONNECTED
                } else _uiState.value.connectionState,
                connectedProfileId = if (_uiState.value.connectedProfileId == profileId) null else _uiState.value.connectedProfileId,
                profiles = updated,
                selectedProfileId = nextSelected,
                rxBytes = if (_uiState.value.connectedProfileId == profileId) 0L else _uiState.value.rxBytes,
                txBytes = if (_uiState.value.connectedProfileId == profileId) 0L else _uiState.value.txBytes
            )
        }
    }

    fun connect(onError: (String) -> Unit) {
        val targetProfile = _uiState.value.activeProfile
        if (targetProfile == null) {
            onError("Önce bir .conf dosyası içe aktarın")
            return
        }
        val cfg = loadConfig(targetProfile.id)
        if (cfg == null) {
            onError("Profil yapılandırması okunamadı")
            return
        }
        val myGen = transitionGen.incrementAndGet()
        desiredConnectedFlag = true
        _uiState.value = _uiState.value.copy(
            selectedProfileId = targetProfile.id,
            connectionState = VpnConnectionState.CONNECTING,
            desiredConnected = true,
            errorMessage = null
        )
        requestTileRefresh()
        scope.launch {
            transitionMutex.withLock {
                // Skip stale connect if a newer connect/disconnect superseded this call
                if (transitionGen.get() != myGen || !desiredConnectedFlag) return@withLock
                if (_uiState.value.connectionState == VpnConnectionState.CONNECTED &&
                    _uiState.value.connectedProfileId == targetProfile.id
                ) {
                    return@withLock
                }
                try {
                    backend.setState(tunnel, Tunnel.State.UP, cfg)
                    activeRunningConfig = cfg
                    if (transitionGen.get() == myGen && desiredConnectedFlag) {
                        _uiState.value = _uiState.value.copy(
                            connectionState = VpnConnectionState.CONNECTED,
                            desiredConnected = true,
                            connectedProfileId = targetProfile.id,
                            errorMessage = null
                        )
                    } else {
                        // A disconnect arrived while UP was completing; tear it down cleanly
                        runCatching { backend.setState(tunnel, Tunnel.State.DOWN, cfg) }
                        activeRunningConfig = null
                        _uiState.value = _uiState.value.copy(
                            connectionState = VpnConnectionState.DISCONNECTED,
                            desiredConnected = false,
                            connectedProfileId = null,
                            rxBytes = 0L,
                            txBytes = 0L,
                            errorMessage = null
                        )
                    }
                    requestTileRefresh()
                } catch (t: Throwable) {
                    if (transitionGen.get() == myGen) {
                        desiredConnectedFlag = false
                        val msg = t.message?.take(120) ?: "Bağlanamadı"
                        _uiState.value = _uiState.value.copy(
                            connectionState = VpnConnectionState.ERROR,
                            desiredConnected = false,
                            connectedProfileId = null,
                            errorMessage = msg
                        )
                        requestTileRefresh()
                        withContext(Dispatchers.Main) { onError(msg) }
                    }
                }
            }
        }
    }

    fun disconnect() {
        val myGen = transitionGen.incrementAndGet()
        desiredConnectedFlag = false
        _uiState.value = _uiState.value.copy(
            desiredConnected = false,
            errorMessage = null
        )
        requestTileRefresh()
        scope.launch {
            transitionMutex.withLock {
                if (transitionGen.get() != myGen || desiredConnectedFlag) return@withLock
                val cfg = activeRunningConfig
                runCatching { backend.setState(tunnel, Tunnel.State.DOWN, cfg) }
                activeRunningConfig = null
                if (transitionGen.get() == myGen && !desiredConnectedFlag) {
                    _uiState.value = _uiState.value.copy(
                        connectionState = VpnConnectionState.DISCONNECTED,
                        desiredConnected = false,
                        connectedProfileId = null,
                        rxBytes = 0L,
                        txBytes = 0L,
                        errorMessage = null
                    )
                    requestTileRefresh()
                }
            }
        }
    }

    private fun profileFile(id: String): File = File(vpnDir, "$id.conf")

    private fun loadConfig(id: String): Config? {
        val f = profileFile(id)
        if (!f.exists()) return null
        return runCatching {
            BufferedReader(f.reader()).use { Config.parse(it) }
        }.getOrNull()
    }

    // Extract display-safe metadata only — NEVER expose private key or preshared key
    private fun extractSafeInfo(id: String, displayName: String, cfg: Config): WireGuardProfileInfo {
        val peer = cfg.peers.firstOrNull()
        val peerEndpoint = peer?.endpoint?.map { it.toString() }?.orElse("—") ?: "—"
        val allowedIps = peer?.allowedIps?.joinToString(", ") { it.toString() }?.ifBlank { "—" } ?: "—"
        val addrs = cfg.`interface`.addresses.joinToString(", ") { it.toString() }.ifBlank { "—" }
        val dns = cfg.`interface`.dnsServers.joinToString(", ") { it.hostAddress ?: it.toString() }.ifBlank { "—" }
        val mtu = cfg.`interface`.mtu.map { it.toString() }.orElse("—")
        return WireGuardProfileInfo(
            id = id,
            name = displayName,
            endpoint = peerEndpoint,
            addresses = addrs,
            dnsServers = dns,
            allowedIps = allowedIps,
            mtu = mtu
        )
    }

    private fun loadPersistedProfiles(): List<WireGuardProfileInfo> {
        val raw = prefs.getString(KEY_PROFILES_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<WireGuardProfileInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank() || !profileFile(id).exists()) continue
                list.add(
                    WireGuardProfileInfo(
                        id = id,
                        name = o.optString("name", "WireGuard"),
                        endpoint = o.optString("endpoint", "—"),
                        addresses = o.optString("addresses", "—"),
                        dnsServers = o.optString("dnsServers", "—"),
                        allowedIps = o.optString("allowedIps", "0.0.0.0/0"),
                        mtu = o.optString("mtu", "—"),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun persistProfiles(list: List<WireGuardProfileInfo>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { p ->
                arr.put(
                    JSONObject().apply {
                        put("id", p.id)
                        put("name", p.name)
                        put("endpoint", p.endpoint)
                        put("addresses", p.addresses)
                        put("dnsServers", p.dnsServers)
                        put("allowedIps", p.allowedIps)
                        put("mtu", p.mtu)
                        put("createdAt", p.createdAt)
                    }
                )
            }
            prefs.edit().putString(KEY_PROFILES_JSON, arr.toString()).apply()
        }
    }

    private fun sanitizeTunnelName(raw: String?): String {
        return raw.orEmpty()
            .replace(Regex("[^a-zA-Z0-9_=-]"), "_")
            .take(15)
            .ifBlank { "xopener_wg" }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    // ---------- BACKUP & RESTORE ----------
    fun exportProfilesJson(): JSONObject {
        val arr = JSONArray()
        _uiState.value.profiles.forEach { profile ->
            val f = profileFile(profile.id)
            if (f.exists()) {
                val rawConf = runCatching { f.readText() }.getOrDefault("")
                if (rawConf.isNotBlank()) {
                    arr.put(
                        JSONObject().apply {
                            put("id", profile.id)
                            put("name", profile.name)
                            put("createdAt", profile.createdAt)
                            put("rawConfig", rawConf)
                        }
                    )
                }
            }
        }
        return JSONObject().apply {
            put("selectedProfileId", _uiState.value.selectedProfileId ?: JSONObject.NULL)
            put("profiles", arr)
        }
    }

    suspend fun importProfilesJson(root: JSONObject): Int = withContext(Dispatchers.IO) {
        val arr = root.optJSONArray("profiles") ?: return@withContext 0
        val current = _uiState.value
        val existingIds = current.profiles.map { it.id }.toSet()
        val restored = ArrayList<WireGuardProfileInfo>()
        val keptIds = HashSet<String>()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rawId = o.optString("id").trim()
            val safeId = rawId.replace(Regex("[^A-Za-z0-9_-]"), "").take(64)
                .ifBlank { UUID.randomUUID().toString() }
            val rawConf = o.optString("rawConfig", "")
            if (rawConf.isBlank()) continue
            val parsed = runCatching { Config.parse(BufferedReader(rawConf.reader())) }.getOrNull()
                ?: continue
            val name = o.optString("name", "WireGuard").trim().take(48).ifBlank { "WireGuard" }
            val createdAt = o.optLong("createdAt", System.currentTimeMillis())
            profileFile(safeId).writeText(rawConf)
            val info = extractSafeInfo(safeId, name, parsed).copy(createdAt = createdAt)
            restored.add(info)
            keptIds.add(safeId)
        }

        if (restored.isEmpty() && arr.length() > 0) {
            return@withContext 0
        }

        val connectedId = current.connectedProfileId
        val disconnectNeeded = connectedId != null && connectedId !in keptIds &&
            current.connectionState == VpnConnectionState.CONNECTED
        if (disconnectNeeded) {
            runCatching { backend.setState(tunnel, Tunnel.State.DOWN, activeRunningConfig) }
            activeRunningConfig = null
        }

        existingIds.filter { it !in keptIds }.forEach { oldId ->
            runCatching { profileFile(oldId).delete() }
        }

        persistProfiles(restored)
        val wantedSelected = root.optString("selectedProfileId").takeIf { it.isNotBlank() && it != "null" }
        val nextSelected = wantedSelected?.takeIf { id -> restored.any { it.id == id } }
            ?: restored.firstOrNull()?.id
        prefs.edit().apply {
            if (nextSelected != null) putString(KEY_SELECTED_PROFILE_ID, nextSelected)
            else remove(KEY_SELECTED_PROFILE_ID)
        }.apply()

        _uiState.value = _uiState.value.copy(
            connectionState = if (disconnectNeeded) VpnConnectionState.DISCONNECTED else _uiState.value.connectionState,
            connectedProfileId = if (disconnectNeeded) null else _uiState.value.connectedProfileId,
            profiles = restored,
            selectedProfileId = nextSelected,
            rxBytes = if (disconnectNeeded) 0L else _uiState.value.rxBytes,
            txBytes = if (disconnectNeeded) 0L else _uiState.value.txBytes,
            errorMessage = null
        )
        restored.size
    }

    companion object {
        private const val PREFS_NAME = "xopener_wireguard_prefs"
        private const val KEY_LEGACY_PROFILE_NAME = "wg_profile_name"
        private const val KEY_PROFILES_JSON = "wg_profiles_json"
        private const val KEY_SELECTED_PROFILE_ID = "wg_selected_profile_id"

        @Volatile
        private var instance: WireGuardVpnManager? = null

        fun getInstance(context: Context): WireGuardVpnManager {
            return instance ?: synchronized(this) {
                instance ?: WireGuardVpnManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
