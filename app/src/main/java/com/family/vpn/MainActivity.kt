package com.family.vpn

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.family.vpn.ui.theme.FamilyVpnTheme
import com.family.vpn.ui.theme.LocalVpnStatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MAX_WIREGUARD_FILE_BYTES = 256 * 1024

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FamilyVpnTheme {
                FamilyVpnScreen()
            }
        }
    }
}

@Composable
fun FamilyVpnScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as FamilyVpnApp
    val configManager = remember { VpnConfigManager(context) }
    val vpnGateRepo = remember { app.vpnGateRepository }
    val vpnController = remember { app.vpnController }
    val scope = rememberCoroutineScope()

    val tunnelState by vpnController.state.collectAsState()
    val freeServers by vpnGateRepo.servers.collectAsState()
    val freeServersUpdatedAt by vpnGateRepo.updatedAtMillis.collectAsState()

    var wireGuardProfiles by remember { mutableStateOf(configManager.getProfiles()) }
    var selectedWireGuardName by remember { mutableStateOf(configManager.getSelectedProfileName()) }
    var selectedSource by remember { mutableStateOf(configManager.getSelectedSource()) }
    var selectedFreeServerId by remember { mutableStateOf(configManager.getSelectedFreeServerId()) }

    var isLoadingFreeServers by remember { mutableStateOf(false) }
    var freeServersError by remember { mutableStateOf<String?>(null) }

    var showServerBrowser by remember { mutableStateOf(false) }
    var serverBrowserInitialTab by remember { mutableIntStateOf(0) }
    var showStartGuide by remember { mutableStateOf(configManager.shouldShowStartGuide()) }
    var localStatusMessage by remember { mutableStateOf<String?>(null) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var pendingConnectAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askedNotificationPermission by remember { mutableStateOf(false) }

    val selectedFreeServer = remember(freeServers, selectedFreeServerId) {
        freeServers.firstOrNull { it.id == selectedFreeServerId } ?: freeServers.firstOrNull()
    }

    val selectedWireGuardProfile = remember(wireGuardProfiles, selectedWireGuardName) {
        wireGuardProfiles.firstOrNull { it.name == selectedWireGuardName }
            ?: wireGuardProfiles.firstOrNull()
    }

    fun refreshFreeServers(showFeedback: Boolean = false) {
        if (isLoadingFreeServers) return
        scope.launch {
            isLoadingFreeServers = true
            freeServersError = null
            try {
                val result = vpnGateRepo.fetchLiveServers()
                if (selectedFreeServerId == null || result.servers.none { it.id == selectedFreeServerId }) {
                    result.servers.firstOrNull()?.let { first ->
                        selectedFreeServerId = first.id
                    }
                }
                if (showFeedback) {
                    localStatusMessage = "Updated ${result.servers.size} free servers."
                }
            } catch (e: Exception) {
                freeServersError = e.localizedMessage ?: "Could not reach VPN Gate right now."
                if (showFeedback) {
                    localStatusMessage = if (freeServers.isNotEmpty()) {
                        "Using saved servers. Live list updates once connected."
                    } else {
                        freeServersError
                    }
                }
            } finally {
                isLoadingFreeServers = false
            }
        }
    }

    LaunchedEffect(Unit) {
        vpnController.syncInitialState()
        val loaded = withContext(Dispatchers.IO) { vpnGateRepo.loadCachedOrSeedServers() }
        if (loaded != null) {
            if (selectedFreeServerId == null || loaded.servers.none { it.id == selectedFreeServerId }) {
                selectedFreeServerId = loaded.servers.firstOrNull()?.id
            }
            if (vpnGateRepo.isCacheStale(loaded.updatedAtMillis)) {
                refreshFreeServers(showFeedback = false)
            }
        } else {
            refreshFreeServers(showFeedback = false)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        pendingConnectAction?.invoke()
        pendingConnectAction = null
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingConnectAction?.invoke()
        } else {
            localStatusMessage = "VPN permission is required to connect."
        }
        pendingConnectAction = null
    }

    fun executeWithVpnPermission(action: () -> Unit) {
        localStatusMessage = null
        vpnController.clearError()

        val prepareIntent: Intent? = runCatching { VpnService.prepare(context) }.getOrNull()
        if (prepareIntent != null) {
            pendingConnectAction = action
            try {
                vpnPermissionLauncher.launch(prepareIntent)
            } catch (_: ActivityNotFoundException) {
                pendingConnectAction = null
                localStatusMessage = "This device does not support Android VPN dialogs."
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotificationPermission) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                askedNotificationPermission = true
                pendingConnectAction = action
                runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }.onFailure {
                    pendingConnectAction = null
                    action()
                }
                return
            }
        }

        action()
    }

    fun startSmartAutoConnect() {
        executeWithVpnPermission {
            vpnController.connectSmartAuto(freeServers.takeIf { it.isNotEmpty() })
        }
    }

    fun connectSelectedServer() {
        when (selectedSource) {
            SelectedServerSource.SMART_AUTO -> startSmartAutoConnect()

            SelectedServerSource.FREE_SERVER -> {
                val target = selectedFreeServer
                if (target == null) {
                    startSmartAutoConnect()
                    return
                }
                configManager.setSelectedFreeServerId(target.id)
                selectedFreeServerId = target.id
                executeWithVpnPermission {
                    vpnController.connectOpenVpn(target)
                }
            }

            SelectedServerSource.WIREGUARD -> {
                val profile = selectedWireGuardProfile
                if (profile == null) {
                    localStatusMessage = "Pick Smart Auto or import a WireGuard config."
                    return
                }
                executeWithVpnPermission {
                    vpnController.connectWireGuard(profile, configManager)
                }
            }
        }
    }

    fun tryNextFreeServer() {
        selectedSource = SelectedServerSource.SMART_AUTO
        configManager.setSmartAutoSelected()
        startSmartAutoConnect()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readBytes()
                            if (bytes.size > MAX_WIREGUARD_FILE_BYTES) {
                                throw IllegalArgumentException("File is too large for a WireGuard config.")
                            }
                            bytes.decodeToString()
                        }.orEmpty()
                    }
                    withContext(Dispatchers.IO) {
                        configManager.parseConfig(text)
                    }
                    configManager.saveCustomConfig("Custom Config", text)
                    wireGuardProfiles = configManager.getProfiles()
                    selectedWireGuardName = configManager.getSelectedProfileName()
                    selectedSource = SelectedServerSource.WIREGUARD
                    localStatusMessage = "WireGuard config imported."
                    showServerBrowser = false
                } catch (e: Exception) {
                    localStatusMessage = "Invalid WireGuard config: ${e.localizedMessage}"
                }
            }
        }
    }

    fun launchWireGuardFilePicker() {
        try {
            filePickerLauncher.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            localStatusMessage = "No file picker found. Use Paste Config instead."
        }
    }

    val lastUpdatedLabel = freeServersUpdatedAt?.let { timestamp ->
        DateUtils.getRelativeTimeSpanString(
            timestamp,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    } ?: if (freeServers.isNotEmpty()) "built-in seed list" else null

    val walkthroughTargets = remember { mutableStateMapOf<WalkthroughTarget, Rect>() }

    Box(modifier = Modifier.fillMaxSize()) {
        FamilyVpnScreenContent(
            tunnelState = tunnelState,
            selectedSource = selectedSource,
            selectedFreeServer = selectedFreeServer,
            selectedWireGuardProfile = selectedWireGuardProfile,
            freeServerCount = freeServers.size,
            isLoadingFreeServers = isLoadingFreeServers,
            localStatusMessage = localStatusMessage,
            onTogglePower = {
                when (tunnelState.status) {
                    VpnConnectionStatus.CONNECTED,
                    VpnConnectionStatus.CONNECTING -> vpnController.disconnect()
                    VpnConnectionStatus.DISCONNECTING -> Unit
                    VpnConnectionStatus.DISCONNECTED -> connectSelectedServer()
                }
            },
            onOpenServerBrowser = { tab ->
                serverBrowserInitialTab = tab
                showServerBrowser = true
            },
            onRefreshFreeServers = { refreshFreeServers(showFeedback = true) },
            onOpenGuide = { showStartGuide = true },
            onTryNextFreeServer = { tryNextFreeServer() },
            onTargetBoundsChanged = { target, rect ->
                walkthroughTargets[target] = rect
            }
        )

        if (showStartGuide) {
            MyanmarWalkthroughOverlay(
                targetBounds = walkthroughTargets,
                initialDontShowAgain = !configManager.shouldShowStartGuide(),
                onFinish = { dontShowAgain ->
                    configManager.setHideStartGuide(dontShowAgain)
                    showStartGuide = false
                }
            )
        }
    }

    if (showServerBrowser) {
        ServerBrowserSheet(
            initialTab = serverBrowserInitialTab,
            freeServers = freeServers,
            isLoadingFreeServers = isLoadingFreeServers,
            freeServersError = freeServersError,
            lastUpdatedLabel = lastUpdatedLabel,
            wireGuardProfiles = wireGuardProfiles,
            selectedSource = selectedSource,
            selectedFreeServerId = selectedFreeServer?.id,
            selectedWireGuardName = selectedWireGuardProfile?.name,
            onSelectSmartAuto = {
                selectedSource = SelectedServerSource.SMART_AUTO
                configManager.setSmartAutoSelected()
                showServerBrowser = false
                localStatusMessage = null
                if (tunnelState.isConnected || tunnelState.status == VpnConnectionStatus.CONNECTING) {
                    startSmartAutoConnect()
                }
            },
            onSelectFreeServer = { server ->
                selectedSource = SelectedServerSource.FREE_SERVER
                selectedFreeServerId = server.id
                configManager.setSelectedFreeServerId(server.id)
                showServerBrowser = false
                if (tunnelState.isConnected || tunnelState.status == VpnConnectionStatus.CONNECTING) {
                    executeWithVpnPermission {
                        vpnController.connectOpenVpn(server)
                    }
                } else {
                    localStatusMessage = null
                }
            },
            onSelectWireGuardProfile = { profile ->
                selectedSource = SelectedServerSource.WIREGUARD
                selectedWireGuardName = profile.name
                configManager.setSelectedProfileName(profile.name)
                showServerBrowser = false
                if (tunnelState.isConnected || tunnelState.status == VpnConnectionStatus.CONNECTING) {
                    executeWithVpnPermission {
                        vpnController.connectWireGuard(profile, configManager)
                    }
                } else {
                    localStatusMessage = null
                }
            },
            onRefreshFreeServers = { refreshFreeServers(showFeedback = false) },
            onImportWireGuard = { launchWireGuardFilePicker() },
            onPasteWireGuard = {
                showServerBrowser = false
                showPasteDialog = true
            },
            onDismiss = { showServerBrowser = false }
        )
    }

    if (showPasteDialog) {
        var text by remember { mutableStateOf(configManager.getSelectedConfigText().orEmpty()) }
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            shape = MaterialTheme.shapes.large,
            title = {
                Text(
                    text = "Paste WireGuard Config",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("[Interface]\nPrivateKey = ...\nAddress = ...") },
                    minLines = 6,
                    maxLines = 10,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    configManager.parseConfig(text)
                                }
                                configManager.saveCustomConfig("Custom Config", text)
                                wireGuardProfiles = configManager.getProfiles()
                                selectedWireGuardName = configManager.getSelectedProfileName()
                                selectedSource = SelectedServerSource.WIREGUARD
                                localStatusMessage = "WireGuard config saved."
                                showPasteDialog = false
                            } catch (e: Exception) {
                                localStatusMessage = "Invalid config: ${e.localizedMessage}"
                            }
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FamilyVpnScreenContent(
    tunnelState: VpnTunnelState,
    selectedSource: SelectedServerSource,
    selectedFreeServer: FreeVpnServer?,
    selectedWireGuardProfile: VpnProfile?,
    freeServerCount: Int,
    isLoadingFreeServers: Boolean,
    localStatusMessage: String?,
    onTogglePower: () -> Unit,
    onOpenServerBrowser: (Int) -> Unit,
    onRefreshFreeServers: () -> Unit,
    onOpenGuide: () -> Unit,
    onTryNextFreeServer: () -> Unit,
    onTargetBoundsChanged: (WalkthroughTarget, Rect) -> Unit = { _, _ -> }
) {
    val statusColors = LocalVpnStatusColors.current

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tunnelState.isConnected, tunnelState.connectedSinceMillis) {
        val since = tunnelState.connectedSinceMillis
        if (tunnelState.isConnected && since != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - since) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val displayedMessage = tunnelState.errorMessage ?: localStatusMessage
    val showTryNextAction = tunnelState.errorMessage != null &&
        selectedSource != SelectedServerSource.WIREGUARD &&
        freeServerCount > 0 &&
        !tunnelState.isConnected &&
        !tunnelState.isBusy

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Clean Google Native Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Family VPN",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = onOpenGuide) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                contentDescription = "Walkthrough guide",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FilledTonalIconButton(
                            onClick = onRefreshFreeServers,
                            enabled = !isLoadingFreeServers,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.onGloballyPositioned { coords ->
                                onTargetBoundsChanged(WalkthroughTarget.REFRESH_BUTTON, coords.boundsInRoot())
                            }
                        ) {
                            if (isLoadingFreeServers) {
                                LoadingIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh free servers",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Clean Flat Center Control
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 20.dp)
                ) {
                    NativeStatusPill(
                        status = tunnelState.status,
                        isReconnecting = tunnelState.isReconnecting
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = when {
                            tunnelState.isConnected -> formatDuration(elapsedSeconds)
                            tunnelState.status == VpnConnectionStatus.CONNECTING && tunnelState.isReconnecting -> "Reconnecting"
                            tunnelState.status == VpnConnectionStatus.CONNECTING -> "Connecting"
                            tunnelState.status == VpnConnectionStatus.DISCONNECTING -> "Disconnecting"
                            else -> "Not connected"
                        },
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = when {
                            tunnelState.isConnected ->
                                tunnelState.activeServerName ?: "Your connection is protected"
                            tunnelState.status == VpnConnectionStatus.CONNECTING ->
                                tunnelState.statusDetail ?: "Finding fastest server..."
                            tunnelState.status == VpnConnectionStatus.DISCONNECTING ->
                                "Closing VPN tunnel..."
                            selectedSource == SelectedServerSource.SMART_AUTO ->
                                "Smart Auto picks the fastest server for you"
                            else ->
                                "Tap the button below to connect"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (tunnelState.isConnected) {
                            statusColors.connectedAccent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(32.dp))

                    NativeFlatPowerButton(
                        status = tunnelState.status,
                        onClick = onTogglePower,
                        onButtonBoundsChanged = { rect ->
                            onTargetBoundsChanged(WalkthroughTarget.POWER_BUTTON, rect)
                        }
                    )
                }

                // Flat Google Settings-style Location Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (displayedMessage != null) {
                        NativeStatusBanner(
                            message = displayedMessage,
                            isError = tunnelState.errorMessage != null,
                            showTryNextAction = showTryNextAction,
                            onTryNext = onTryNextFreeServer
                        )
                    }

                    NativeLocationCard(
                        selectedSource = selectedSource,
                        selectedFreeServer = selectedFreeServer,
                        selectedWireGuardProfile = selectedWireGuardProfile,
                        tunnelState = tunnelState,
                        freeServerCount = freeServerCount,
                        isLoadingFreeServers = isLoadingFreeServers,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            onTargetBoundsChanged(WalkthroughTarget.SERVER_CARD, coords.boundsInRoot())
                        },
                        onClick = {
                            onOpenServerBrowser(
                                if (selectedSource == SelectedServerSource.WIREGUARD) 1 else 0
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NativeStatusPill(
    status: VpnConnectionStatus,
    isReconnecting: Boolean
) {
    val statusColors = LocalVpnStatusColors.current

    val containerColor = when (status) {
        VpnConnectionStatus.CONNECTED -> statusColors.connectedContainer
        VpnConnectionStatus.CONNECTING,
        VpnConnectionStatus.DISCONNECTING -> statusColors.connectingContainer
        VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when (status) {
        VpnConnectionStatus.CONNECTED -> statusColors.onConnectedContainer
        VpnConnectionStatus.CONNECTING,
        VpnConnectionStatus.DISCONNECTING -> statusColors.onConnectingContainer
        VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dotColor = when (status) {
        VpnConnectionStatus.CONNECTED -> statusColors.connectedAccent
        VpnConnectionStatus.CONNECTING,
        VpnConnectionStatus.DISCONNECTING -> statusColors.connectingAccent
        VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.outline
    }

    val label = when (status) {
        VpnConnectionStatus.CONNECTED -> "Protected"
        VpnConnectionStatus.CONNECTING -> if (isReconnecting) "Reconnecting" else "Connecting"
        VpnConnectionStatus.DISCONNECTING -> "Disconnecting"
        VpnConnectionStatus.DISCONNECTED -> "Disconnected"
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeFlatPowerButton(
    status: VpnConnectionStatus,
    onClick: () -> Unit,
    onButtonBoundsChanged: (Rect) -> Unit = {}
) {
    val statusColors = LocalVpnStatusColors.current

    // Clean flat Material 3 Expressive shape morph (no 3D shadows, no gradients, no glow)
    val buttonCorner by animateDpAsState(
        targetValue = when (status) {
            VpnConnectionStatus.DISCONNECTED -> 48.dp
            else -> 90.dp
        },
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "flatPowerCorner"
    )

    val containerColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> statusColors.connectedContainer
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> statusColors.connectingContainer
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.primary
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "powerContainer"
    )

    val contentColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> statusColors.onConnectedContainer
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> statusColors.onConnectingContainer
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onPrimary
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "powerContent"
    )

    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(180.dp)
            .onGloballyPositioned { coords ->
                onButtonBoundsChanged(coords.boundsInRoot())
            },
        shape = RoundedCornerShape(buttonCorner),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING) {
                LoadingIndicator(
                    color = contentColor,
                    modifier = Modifier.size(52.dp)
                )
            } else {
                Icon(
                    imageVector = if (status == VpnConnectionStatus.CONNECTED) {
                        Icons.Default.GppGood
                    } else {
                        Icons.Default.PowerSettingsNew
                    },
                    contentDescription = null,
                    modifier = Modifier.size(48.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when (status) {
                    VpnConnectionStatus.CONNECTED -> "Connected"
                    VpnConnectionStatus.CONNECTING -> "Cancel"
                    VpnConnectionStatus.DISCONNECTING -> "Stopping"
                    VpnConnectionStatus.DISCONNECTED -> "Connect"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun NativeLocationCard(
    selectedSource: SelectedServerSource,
    selectedFreeServer: FreeVpnServer?,
    selectedWireGuardProfile: VpnProfile?,
    tunnelState: VpnTunnelState,
    freeServerCount: Int,
    isLoadingFreeServers: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val displayedFreeServer = when {
        tunnelState.activeFreeServer != null && selectedSource != SelectedServerSource.WIREGUARD ->
            tunnelState.activeFreeServer
        selectedSource == SelectedServerSource.FREE_SERVER -> selectedFreeServer
        else -> null
    }

    val protocolText = when {
        tunnelState.activeProtocol == VpnProtocol.OPENVPN -> "OpenVPN"
        tunnelState.activeProtocol == VpnProtocol.WIREGUARD -> "WireGuard"
        selectedSource == SelectedServerSource.WIREGUARD -> "WireGuard"
        else -> "OpenVPN"
    }

    val latencyText = when {
        selectedSource == SelectedServerSource.WIREGUARD -> "Direct"
        displayedFreeServer?.effectivePingMs != null -> "${displayedFreeServer.effectivePingMs} ms"
        selectedSource == SelectedServerSource.SMART_AUTO -> "Auto"
        else -> "--"
    }

    val speedOrAutoText = when {
        selectedSource == SelectedServerSource.SMART_AUTO -> "Auto-switch"
        displayedFreeServer != null -> displayedFreeServer.formattedSpeed
        else -> "Private"
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    color = when {
                        selectedSource == SelectedServerSource.SMART_AUTO && displayedFreeServer == null ->
                            MaterialTheme.colorScheme.primaryContainer
                        selectedSource == SelectedServerSource.WIREGUARD ->
                            MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            selectedSource == SelectedServerSource.WIREGUARD -> {
                                Icon(
                                    imageVector = Icons.Default.VpnKey,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            displayedFreeServer != null -> {
                                Text(
                                    text = displayedFreeServer.flagEmoji,
                                    fontSize = 24.sp
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Default.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            selectedSource == SelectedServerSource.WIREGUARD ->
                                selectedWireGuardProfile?.name ?: "Private WireGuard"
                            selectedSource == SelectedServerSource.SMART_AUTO && displayedFreeServer != null ->
                                "Smart Auto • ${displayedFreeServer.countryLong}"
                            selectedSource == SelectedServerSource.SMART_AUTO ->
                                "Smart Auto (Fastest)"
                            displayedFreeServer != null ->
                                displayedFreeServer.countryLong
                            isLoadingFreeServers ->
                                "Loading servers..."
                            else ->
                                "Choose location"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = when {
                            selectedSource == SelectedServerSource.WIREGUARD ->
                                "Private WireGuard config"
                            selectedSource == SelectedServerSource.SMART_AUTO && displayedFreeServer != null ->
                                "${displayedFreeServer.hostName} • Auto-reconnect"
                            selectedSource == SelectedServerSource.SMART_AUTO ->
                                if (freeServerCount > 0) "$freeServerCount free servers available"
                                else "Tests & picks fastest server"
                            displayedFreeServer != null ->
                                "${displayedFreeServer.hostName} • ${displayedFreeServer.transportProtocol}"
                            else ->
                                "Tap to browse free servers"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = onClick,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Change",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetricItem(
                    label = "Protocol",
                    value = protocolText,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(26.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedSource != SelectedServerSource.WIREGUARD && displayedFreeServer?.effectivePingMs != null) {
                        SignalBars(
                            pingMs = displayedFreeServer.effectivePingMs,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                    MetricItem(
                        label = "Ping",
                        value = latencyText
                    )
                }
                VerticalDivider(
                    modifier = Modifier.height(26.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
                MetricItem(
                    label = if (selectedSource == SelectedServerSource.SMART_AUTO) "Mode" else "Speed",
                    value = speedOrAutoText,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MetricItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun NativeStatusBanner(
    message: String,
    isError: Boolean,
    showTryNextAction: Boolean,
    onTryNext: () -> Unit
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isError) Icons.Default.WarningAmber else Icons.Default.Bolt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }

            if (showTryNextAction) {
                Spacer(modifier = Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = onTryNext,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Auto-find fastest",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun ProtocolBadge(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
fun SignalBars(
    pingMs: Int?,
    modifier: Modifier = Modifier
) {
    val activeBars = when {
        pingMs == null -> 1
        pingMs <= 35 -> 4
        pingMs <= 80 -> 3
        pingMs <= 160 -> 2
        else -> 1
    }
    val activeColor = pingQualityColor(pingMs)
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val heights = listOf(6.dp, 10.dp, 14.dp, 18.dp)
        heights.forEachIndexed { index, barHeight ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (index < activeBars) activeColor else inactiveColor)
            )
        }
    }
}

@Composable
fun pingQualityColor(pingMs: Int?): Color {
    val statusColors = LocalVpnStatusColors.current
    return when {
        pingMs == null -> MaterialTheme.colorScheme.onSurfaceVariant
        pingMs <= 50 -> statusColors.signalGood
        pingMs <= 150 -> statusColors.signalMedium
        else -> statusColors.signalWeak
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

@Preview(name = "Google Native Light", showSystemUi = true)
@Composable
private fun FamilyVpnLightPreview() {
    val sampleServer = FreeVpnServer(
        id = "public-vpn-252-219.100.37.175",
        hostName = "public-vpn-252",
        ip = "219.100.37.175",
        score = 2939200,
        pingMs = 16,
        speedBps = 249_247_410L,
        countryLong = "Japan",
        countryShort = "JP",
        sessions = 49,
        uptimeMs = 4756023521L,
        operator = "Academic",
        ovpnConfig = "",
        transportProtocol = "TCP"
    )
    FamilyVpnTheme(darkTheme = false, dynamicColor = false) {
        FamilyVpnScreenContent(
            tunnelState = VpnTunnelState(status = VpnConnectionStatus.DISCONNECTED),
            selectedSource = SelectedServerSource.SMART_AUTO,
            selectedFreeServer = sampleServer,
            selectedWireGuardProfile = null,
            freeServerCount = 97,
            isLoadingFreeServers = false,
            localStatusMessage = null,
            onTogglePower = {},
            onOpenServerBrowser = {},
            onRefreshFreeServers = {},
            onOpenGuide = {},
            onTryNextFreeServer = {}
        )
    }
}

@Preview(name = "Google Native Dark Connected", showSystemUi = true)
@Composable
private fun FamilyVpnDarkConnectedPreview() {
    val sampleServer = FreeVpnServer(
        id = "public-vpn-120-219.100.37.101",
        hostName = "public-vpn-120",
        ip = "219.100.37.101",
        score = 2759801,
        pingMs = 19,
        speedBps = 469_463_512L,
        countryLong = "Japan",
        countryShort = "JP",
        sessions = 105,
        uptimeMs = 4756064078L,
        operator = "Academic",
        ovpnConfig = "",
        transportProtocol = "TCP",
        measuredPingMs = 14
    )
    FamilyVpnTheme(darkTheme = true, dynamicColor = false) {
        FamilyVpnScreenContent(
            tunnelState = VpnTunnelState(
                status = VpnConnectionStatus.CONNECTED,
                activeProtocol = VpnProtocol.OPENVPN,
                activeServerName = sampleServer.displayName,
                activeFreeServer = sampleServer,
                isAutoSelected = true,
                connectedSinceMillis = System.currentTimeMillis() - 872_000L
            ),
            selectedSource = SelectedServerSource.SMART_AUTO,
            selectedFreeServer = sampleServer,
            selectedWireGuardProfile = null,
            freeServerCount = 97,
            isLoadingFreeServers = false,
            localStatusMessage = null,
            onTogglePower = {},
            onOpenServerBrowser = {},
            onRefreshFreeServers = {},
            onOpenGuide = {},
            onTryNextFreeServer = {}
        )
    }
}
