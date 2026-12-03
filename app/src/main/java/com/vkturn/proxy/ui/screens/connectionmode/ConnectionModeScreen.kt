@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.vkturn.proxy.ui.screens.connectionmode

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkturn.proxy.R
import com.vkturn.proxy.data.config.ClientConfig
import com.vkturn.proxy.data.config.ProxyMode
import com.vkturn.proxy.data.config.TunnelTransport
import com.vkturn.proxy.data.server.ServerOpts
import com.vkturn.proxy.ui.util.HapticUtil
import com.vkturn.proxy.ui.components.ApplyFab
import com.vkturn.proxy.ui.components.ChoiceOption
import com.vkturn.proxy.ui.components.ConnectedChoiceRow
import com.vkturn.proxy.ui.components.FabClearance
import com.vkturn.proxy.ui.components.InlineNoticeCard
import com.vkturn.proxy.ui.components.SectionLabel
import com.vkturn.proxy.ui.components.SettingsCard
import com.vkturn.proxy.ui.components.SettingsContentMaxWidth
import com.vkturn.proxy.ui.components.SettingsEntryRow
import com.vkturn.proxy.ui.components.SettingsFieldSlot
import com.vkturn.proxy.ui.components.SettingsSwitchRow
import com.vkturn.proxy.ui.components.UdpTcpSegmented
import com.vkturn.proxy.ui.screens.splittunnel.SplitTunnelModal
import com.vkturn.proxy.ui.theme.Spacing
import com.vkturn.proxy.viewmodel.proxy.ProxyViewModel
import com.vkturn.proxy.viewmodel.server.ServerConfigViewModel
import com.vkturn.proxy.viewmodel.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ConnectionModeScreen(
    settingsViewModel: SettingsViewModel,
    serverConfigViewModel: ServerConfigViewModel,
    proxyViewModel: ProxyViewModel,
    serverId: String? = null,
    onBack: (() -> Unit)? = null
) {
    val snapshot by serverConfigViewModel.serversSnapshot.collectAsStateWithLifecycle()
    val activeClient by serverConfigViewModel.clientConfig.collectAsStateWithLifecycle()
    val privacyMode by settingsViewModel.privacyMode.collectAsStateWithLifecycle()
    val status by proxyViewModel.status.collectAsStateWithLifecycle()

    val server = serverId?.let { id -> snapshot.list.firstOrNull { it.id == id } }
    val saved = server?.client ?: activeClient
    val savedOpts = server?.opts ?: snapshot.active?.opts ?: ServerOpts()
    val isActive = serverId == null || serverId == snapshot.activeId

    fun clientEdit(transform: (ClientConfig) -> ClientConfig) {
        val targetId = serverId ?: snapshot.activeId ?: return
        serverConfigViewModel.updateServerClient(targetId, transform)
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // userPickedVpn сохраняет выбор на время сессии (чтобы выбор не мигал).
    var userPickedVpn by remember(serverId, saved.tunnelTransport) { mutableStateOf<Boolean?>(null) }
    val isVpn = userPickedVpn ?: (saved.tunnelTransport != TunnelTransport.NONE)
    var userPickedHysteria by remember(serverId, saved.tunnelTransport) { mutableStateOf<Boolean?>(null) }
    val isHysteria = userPickedHysteria ?: (saved.tunnelTransport == TunnelTransport.HYSTERIA)

    val fieldsKey = serverId ?: snapshot.activeId
    var wgConfig by remember(fieldsKey) { mutableStateOf(saved.wireGuardConfig) }
    var wgName by remember(fieldsKey) { mutableStateOf(saved.wireGuardTunnelName) }
    var hyServer by remember(fieldsKey) { mutableStateOf(saved.hysteriaServer) }
    var hyPassword by remember(fieldsKey) { mutableStateOf(saved.hysteriaPassword) }
    var hyServerName by remember(fieldsKey) { mutableStateOf(saved.hysteriaServerName) }
    var hyPin by remember(fieldsKey) { mutableStateOf(saved.hysteriaPin) }
    var hyInsecure by remember(fieldsKey) { mutableStateOf(saved.hysteriaInsecure) }

    // Проброс и ARQ - черновики: рестарт пары клиент+сервер идёт по "Применить".
    var isTcp by remember(fieldsKey, savedOpts.proxyMode) { mutableStateOf(savedOpts.tcpMode) }
    var kcpDraft by remember(fieldsKey, savedOpts.kcp) { mutableStateOf(savedOpts.kcp) }
    var bondDraft by remember(fieldsKey, saved.bond) { mutableStateOf(saved.bond) }
    val forwardDirty = isTcp != savedOpts.tcpMode || kcpDraft != savedOpts.kcp || bondDraft != saved.bond
    val forwardVisible = !isVpn && forwardDirty
    val applyBlocked = if (isTcp && !kcpDraft.valid) stringResource(R.string.apply_blocked_arq) else null

    fun applyForward() {
        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
        serverConfigViewModel.applyForwardConfig(
            serverId,
            if (isTcp) ProxyMode.TCP else ProxyMode.UDP,
            kcpDraft,
            bondDraft
        )
        onBack?.invoke()
    }

    fun persistVpn(vpn: Boolean = isVpn, hysteria: Boolean = isHysteria) {
        clientEdit {
            it.copy(
                tunnelTransport = when {
                    !vpn -> TunnelTransport.NONE
                    hysteria -> TunnelTransport.HYSTERIA
                    else -> TunnelTransport.WIREGUARD
                },
                wireGuardConfig = wgConfig.trim(),
                wireGuardTunnelName = wgName.trim().ifBlank { TunnelTransport.DEFAULT_TUNNEL_NAME },
                hysteriaServer = hyServer.trim(),
                hysteriaPassword = hyPassword,
                hysteriaServerName = hyServerName.trim(),
                hysteriaPin = hyPin.trim(),
                hysteriaInsecure = hyInsecure
            )
        }
    }

    var showSplitSheet by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isActive) { if (!isActive) showSplitSheet = false }

    var vpnDirty by remember(fieldsKey) { mutableStateOf(false) }
    var pendingSave by remember(fieldsKey) { mutableStateOf(false) }

    LaunchedEffect(fieldsKey, saved) {
        if (vpnDirty) return@LaunchedEffect
        wgConfig = saved.wireGuardConfig
        wgName = saved.wireGuardTunnelName
        hyServer = saved.hysteriaServer
        hyPassword = saved.hysteriaPassword
        hyServerName = saved.hysteriaServerName
        hyPin = saved.hysteriaPin
        hyInsecure = saved.hysteriaInsecure
    }

    LaunchedEffect(fieldsKey, wgConfig, wgName, hyServer, hyPassword, hyServerName, hyPin, hyInsecure) {
        if (!vpnDirty) return@LaunchedEffect
        pendingSave = true
        delay(600)
        persistVpn()
        pendingSave = false
    }
    val flush by rememberUpdatedState { persistVpn() }
    DisposableEffect(Unit) {
        onDispose { if (pendingSave) flush() }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (!text.isNullOrBlank()) {
                    wgConfig = text
                    vpnDirty = true
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                }
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.connection_mode_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(shapes = IconButtonDefaults.shapes(), onClick = onBack) {
                            Icon(
                                painterResource(R.drawable.arrow_back_24px),
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ApplyFab(visible = forwardVisible, blockedReason = applyBlocked, onApply = { applyForward() })
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = SettingsContentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg)
            ) {
                ConnectedChoiceRow(
                    options = listOf(
                        ChoiceOption(false, stringResource(R.string.mode_proxy)),
                        ChoiceOption(true, stringResource(R.string.mode_vpn))
                    ),
                    selected = isVpn,
                    onSelect = { vpn ->
                        userPickedVpn = vpn
                        persistVpn(vpn = vpn)
                        if (vpn) {
                            // Встроенный туннель живёт только поверх udp: иначе сервер
                            // остался бы поднят в tcp и отклонял бы наши сессии.
                            isTcp = false
                            if (savedOpts.tcpMode) serverConfigViewModel.setProxyMode(serverId, ProxyMode.UDP)
                        }
                    }
                )

                Text(
                    stringResource(if (isVpn) R.string.mode_vpn_desc else R.string.mode_proxy_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!isVpn) {
                    SectionLabel(stringResource(R.string.forward_section))
                    SettingsCard {
                        SettingsFieldSlot {
                            UdpTcpSegmented(
                                tcp = isTcp,
                                onTcp = { isTcp = it },
                                label = stringResource(R.string.tcp_forward_mode)
                            )
                            Text(
                                stringResource(
                                    if (isTcp) R.string.forward_tcp_desc else R.string.forward_udp_desc
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                stringResource(R.string.forward_server_match),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (isTcp) InlineNoticeCard(stringResource(R.string.forward_tcp_foreign_vpn))
                        }
                    }

                    if (isTcp) {
                        SettingsCard {
                            SettingsSwitchRow(
                                title = stringResource(R.string.bond_title),
                                subtitle = stringResource(R.string.bond_desc),
                                checked = bondDraft,
                                onCheckedChange = { bondDraft = it }
                            )
                        }
                        KcpCard(profile = kcpDraft, onProfile = { kcpDraft = it })
                    }
                } else {
                    SectionLabel(stringResource(R.string.vpn_protocol_section))
                    ConnectedChoiceRow(
                        options = listOf(
                            ChoiceOption(false, stringResource(R.string.vpn_protocol_wireguard)),
                            ChoiceOption(true, stringResource(R.string.vpn_protocol_hysteria))
                        ),
                        selected = isHysteria,
                        onSelect = { hy ->
                            userPickedHysteria = hy
                            persistVpn(hysteria = hy)
                        }
                    )

                    if (isHysteria) {
                        val fetchTarget = serverId ?: snapshot.activeId
                        val fetchState by serverConfigViewModel.hysteriaState.collectAsStateWithLifecycle()
                        HysteriaConfigCard(
                            fetchState = fetchState,
                            onFetch = fetchTarget?.let { id ->
                                { serverConfigViewModel.fetchHysteria(id) }
                            },
                            server = hyServer,
                            onServer = { hyServer = it; vpnDirty = true },
                            password = hyPassword,
                            onPassword = { hyPassword = it; vpnDirty = true },
                            serverName = hyServerName,
                            onServerName = { hyServerName = it; vpnDirty = true },
                            pin = hyPin,
                            onPin = { hyPin = it; vpnDirty = true },
                            insecure = hyInsecure,
                            onInsecure = { hyInsecure = it; vpnDirty = true },
                            privacyMode = privacyMode
                        )
                    } else {
                        WireGuardConfigCard(
                            wgConfig = wgConfig,
                            onWgConfig = { wgConfig = it; vpnDirty = true },
                            wgName = wgName,
                            onWgName = { wgName = it; vpnDirty = true },
                            privacyMode = privacyMode,
                            onLoadFile = { filePicker.launch("*/*") }
                        )
                    }

                    SectionLabel(stringResource(R.string.split_tunnel_title))
                    SettingsCard {
                        SettingsEntryRow(
                            iconRes = R.drawable.mobile_24px,
                            title = stringResource(R.string.split_tunnel_title),
                            trailingRes = R.drawable.unfold_more_24px,
                            enabled = isActive,
                            onClick = { showSplitSheet = true }
                        )
                    }
                }

                Spacer(Modifier.height(if (forwardVisible) FabClearance else Spacing.xxl))
            }
        }
    }

    if (showSplitSheet && isActive) {
        val effective by serverConfigViewModel.clientConfig
            .collectAsStateWithLifecycle()
        SplitTunnelModal(
            mode = effective.splitTunnelMode,
            apps = effective.splitTunnelApps,
            locked = status.busy,
            onModeChange = serverConfigViewModel::setSplitTunnelMode,
            onAppsChange = serverConfigViewModel::setSplitTunnelApps,
            shared = effective.splitTunnelShared,
            sharedUsage = serverConfigViewModel.splitSharedUsage.collectAsStateWithLifecycle(0 to 0).value,
            onSharedChange = serverConfigViewModel::setSplitShared,
            onDismiss = { showSplitSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    }
}
