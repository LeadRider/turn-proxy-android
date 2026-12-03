package com.vkturn.proxy.viewmodel.share

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkturn.proxy.data.AppPreferences
import com.vkturn.proxy.data.DnsList
import com.vkturn.proxy.data.config.ClientConfig
import com.vkturn.proxy.data.config.DnsMode
import com.vkturn.proxy.data.config.HostPort
import com.vkturn.proxy.data.config.KcpProfile
import com.vkturn.proxy.data.config.ObfProfile
import com.vkturn.proxy.data.config.Provider
import com.vkturn.proxy.data.config.ProxyMode
import com.vkturn.proxy.data.server.Server
import com.vkturn.proxy.data.server.ServerOpts
import com.vkturn.proxy.data.config.SshConfig
import com.vkturn.proxy.data.config.TunnelTransport
import com.vkturn.proxy.data.share.FreeturnLink
import com.vkturn.proxy.domain.share.LinkImportBus
import com.vkturn.proxy.viewmodel.HapticEvent
import com.vkturn.proxy.viewmodel.Haptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportUiState(
    val link: FreeturnLink? = null,
    val serverName: String = "",
    val callLink: String = "",
    val duplicateAddress: Boolean = false,
    val duplicateConf: Boolean = false,
    val parseError: Boolean = false,
    val saving: Boolean = false,
    val saveError: Boolean = false,
    val saved: Boolean = false
) {
    val canConfirm: Boolean
        get() = link != null && !saving && !saved &&
            (link.provider != Provider.RELAY || callLink.isNotBlank())
}

class ImportViewModel(
    private val prefs: AppPreferences,
    bus: LinkImportBus,
    private val haptics: Haptics
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportUiState())
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    val privacyMode: StateFlow<Boolean> = prefs.privacyModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch {
            bus.links.collect(::offer)
        }
    }

    private suspend fun offer(raw: String) {
        if (_uiState.value.saving) return
        FreeturnLink.parse(raw).mapCatching { it.also(::requireUsable) }.fold(
            onSuccess = { link ->
                val servers = prefs.serversSnapshot.first().list
                val normalizedConf = link.wgConf.trim()
                _uiState.value = ImportUiState(
                    link = link,
                    serverName = link.name.ifBlank { link.peer.substringBefore(':') },
                    callLink = link.callLink.trim(),
                    duplicateAddress = servers.any {
                        it.client.serverAddress.equals(link.peer, ignoreCase = true)
                    },
                    duplicateConf = normalizedConf.isNotEmpty() && servers.any {
                        it.client.wireGuardConfig.trim() == normalizedConf
                    }
                )
            },
            onFailure = {
                haptics.perform(HapticEvent.ERROR)
                _uiState.value = ImportUiState(parseError = true)
            }
        )
    }

    fun setServerName(name: String) = _uiState.update { it.copy(serverName = name) }

    fun setCallLink(value: String) = _uiState.update { it.copy(callLink = value) }

    fun confirm(fallbackName: String) {
        val st = _uiState.value
        val link = st.link ?: return
        if (!st.canConfirm) return
        _uiState.update { it.copy(saving = true, saveError = false) }
        viewModelScope.launch {
            val saved = try {
                prefs.addServer(buildServer(link, st, fallbackName), activate = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (saved == null) {
                haptics.perform(HapticEvent.ERROR)
                _uiState.update { it.copy(saving = false, saveError = true) }
                return@launch
            }
            haptics.perform(HapticEvent.SUCCESS)
            _uiState.update { it.copy(saving = false, saved = true) }
        }
    }

    fun dismiss() {
        if (_uiState.value.saving) return
        _uiState.value = ImportUiState()
    }

    // Незнакомый провайдер или непригодную обфускацию отбиваем на входе: профиль
    // стартовал бы с конфигом, который отвергнет ядро или сервер.
    private fun requireUsable(link: FreeturnLink) {
        require(link.provider in Provider.VALUES) { "unknown provider" }
        link.hysteria?.let {
            require(it.password.isNotBlank()) { "hysteria password is empty" }
            require(it.pin.isBlank() || it.pin.matches(Regex("^[0-9a-fA-F]{64}$"))) { "bad hysteria pin" }
        }
        require(!link.bond || (link.mode == ProxyMode.TCP && link.wgConf.isBlank())) { "bond requires TCP proxy" }
        if (link.obfProfile.isBlank() || link.obfProfile == ObfProfile.NONE) return
        require(link.obfProfile in ObfProfile.VALUES) { "unknown obf profile" }
        require(ObfProfile.isValidKey(link.obfKey)) { "bad obf key" }
    }

    private fun buildServer(link: FreeturnLink, st: ImportUiState, fallbackName: String): Server {
        val wgConf = link.wgConf.trim()
        return Server(
            name = st.serverName.trim().ifBlank { fallbackName },
            ssh = SshConfig(),
            client = ClientConfig(
                serverAddress = link.peer,
                callLink = st.callLink.trim(),
                provider = link.provider,
                useUdp = link.transport == "udp",
                bond = link.bond,
                threads = link.n.takeIf { it > 0 } ?: ClientConfig.DEFAULT_THREADS,
                streamsPerCred = link.streamsPerCred.takeIf { it > 0 }
                    ?: ClientConfig.DEFAULT_STREAMS_PER_CRED,
                tunnelTransport = when {
                    link.hysteria != null -> TunnelTransport.HYSTERIA
                    wgConf.isNotEmpty() -> TunnelTransport.WIREGUARD
                    else -> TunnelTransport.NONE
                },
                wireGuardConfig = wgConf,
                hysteriaServer = link.peer,
                hysteriaPassword = link.hysteria?.password.orEmpty(),
                hysteriaPin = link.hysteria?.pin?.lowercase().orEmpty(),
                hysteriaServerName = link.hysteria?.serverName.orEmpty(),
                clientId = link.clientId.trim(),
                dnsMode = link.dnsMode.takeIf { it in DnsMode.VALUES } ?: DnsMode.AUTO,
                customDns = DnsList.normalize(link.dnsServers),
                localPort = link.listen.takeIf(HostPort::isValid) ?: ClientConfig.DEFAULT_LOCAL_PORT
            ),
            opts = ServerOpts(
                obfProfile = link.obfProfile.ifBlank { ObfProfile.NONE },
                obfKey = link.obfKey,
                obfTimingMs = link.obfTimingMs.coerceIn(0, ObfProfile.TIMING_MAX),
                proxyMode = if (link.mode == ProxyMode.TCP) ProxyMode.TCP else ProxyMode.UDP,
                kcp = link.kcp ?: KcpProfile.DEFAULT
            )
        )
    }
}
