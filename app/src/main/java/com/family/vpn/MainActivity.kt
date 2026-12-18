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
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.family.vpn.ui.theme.VpnColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MAX_WIREGUARD_FILE_BYTES = 256 * 1024

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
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
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
    val topGlowColor by animateColorAsState(
        targetValue = when (tunnelState.status) {
            VpnConnectionStatus.CONNECTED -> VpnColors.BackgroundTopConnected
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> VpnColors.BackgroundTopConnecting
            VpnConnectionStatus.DISCONNECTED -> VpnColors.BackgroundTopIdle
        },
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "bgTopGlow"
    )

    val accentColor by animateColorAsState(
        targetValue = when (tunnelState.status) {
            VpnConnectionStatus.CONNECTED -> VpnColors.ConnectedGreen
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> VpnColors.ConnectingAmber
            VpnConnectionStatus.DISCONNECTED -> VpnColors.AccentBlue
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "accentColor"
    )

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        topGlowColor,
                        VpnColors.BackgroundDeep,
                        VpnColors.BackgroundDeep
                    )
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Expressive Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(VpnColors.AccentBlue, VpnColors.AccentCyan)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Family VPN",
                        style = MaterialTheme.typography.titleLarge,
                        color = VpnColors.TextPrimary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(
                        onClick = onOpenGuide,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = VpnColors.TextSecondary
                        ),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "Walkthrough guide",
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onRefreshFreeServers,
                        enabled = !isLoadingFreeServers,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = VpnColors.TextSecondary
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .onGloballyPositioned { coords ->
                                onTargetBoundsChanged(WalkthroughTarget.REFRESH_BUTTON, coords.boundsInRoot())
                            }
                    ) {
                        if (isLoadingFreeServers) {
                            LoadingIndicator(
                                color = VpnColors.AccentCyan,
                                modifier = Modifier.size(24.dp)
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

            // Expressive Hero Section — Simple, Bold, Unmistakable
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(vertical = 16.dp)
            ) {
                StatusPill(
                    status = tunnelState.status,
                    isReconnecting = tunnelState.isReconnecting,
                    accentColor = accentColor
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = when {
                        tunnelState.isConnected -> formatDuration(elapsedSeconds)
                        tunnelState.status == VpnConnectionStatus.CONNECTING && tunnelState.isReconnecting -> "Reconnecting"
                        tunnelState.status == VpnConnectionStatus.CONNECTING -> "Connecting"
                        tunnelState.status == VpnConnectionStatus.DISCONNECTING -> "Stopping"
                        else -> "Tap to Connect"
                    },
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = VpnColors.TextPrimary
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = when {
                        tunnelState.isConnected ->
                            tunnelState.activeServerName ?: "Your connection is private"
                        tunnelState.status == VpnConnectionStatus.CONNECTING ->
                            tunnelState.statusDetail ?: "Finding fastest reliable server..."
                        tunnelState.status == VpnConnectionStatus.DISCONNECTING ->
                            "Closing secure tunnel..."
                        selectedSource == SelectedServerSource.SMART_AUTO ->
                            "Smart Auto picks the fastest server for you"
                        else ->
                            "One tap to protect your internet"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (tunnelState.isConnected) VpnColors.ConnectedGreen else VpnColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(26.dp))

                ExpressivePowerButton(
                    status = tunnelState.status,
                    onClick = onTogglePower,
                    onButtonBoundsChanged = { rect ->
                        onTargetBoundsChanged(WalkthroughTarget.POWER_BUTTON, rect)
                    }
                )
            }

            // Single Clean Bottom Location Card (Tap anywhere to change country or WireGuard)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (displayedMessage != null) {
                    StatusMessageBanner(
                        message = displayedMessage,
                        isError = tunnelState.errorMessage != null,
                        showTryNextAction = showTryNextAction,
                        onTryNext = onTryNextFreeServer
                    )
                }

                ExpressiveLocationCard(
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

@Composable
private fun StatusPill(
    status: VpnConnectionStatus,
    isReconnecting: Boolean,
    accentColor: Color
) {
    val infiniteTransition = rememberInfiniteTransition(label = "dotPulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotAlpha"
    )

    val label = when (status) {
        VpnConnectionStatus.CONNECTED -> "PROTECTED"
        VpnConnectionStatus.CONNECTING -> if (isReconnecting) "RECONNECTING" else "CONNECTING"
        VpnConnectionStatus.DISCONNECTING -> "DISCONNECTING"
        VpnConnectionStatus.DISCONNECTED -> "OFF"
    }

    val color = if (status == VpnConnectionStatus.DISCONNECTED) {
        VpnColors.TextSecondary
    } else {
        accentColor
    }

    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        color.copy(
                            alpha = if (status == VpnConnectionStatus.CONNECTING) dotAlpha else 1f
                        )
                    )
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressivePowerButton(
    status: VpnConnectionStatus,
    onClick: () -> Unit,
    onButtonBoundsChanged: (Rect) -> Unit = {}
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status == VpnConnectionStatus.CONNECTING) 1400 else 2800,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseProgress"
    )
    val breatheScale by infiniteTransition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breatheScale"
    )

    // Material 3 Expressive spring-driven shape morphing: Squircle (idle) <-> Circle (active)
    val buttonCorner by animateDpAsState(
        targetValue = when (status) {
            VpnConnectionStatus.DISCONNECTED -> 52.dp
            else -> 92.dp
        },
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "expressiveShapeMorph"
    )
    val outerCorner by animateDpAsState(
        targetValue = when (status) {
            VpnConnectionStatus.DISCONNECTED -> 62.dp
            else -> 104.dp
        },
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "outerShapeMorph"
    )

    val primaryColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> VpnColors.ConnectedGreen
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> VpnColors.ConnectingAmber
            VpnConnectionStatus.DISCONNECTED -> VpnColors.AccentBlue
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "orbPrimary"
    )

    val secondaryColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> VpnColors.ConnectedGreenDark
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> VpnColors.ConnectingAmberDark
            VpnConnectionStatus.DISCONNECTED -> VpnColors.AccentIndigo
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "orbSecondary"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val innerShape = RoundedCornerShape(buttonCorner)
    val outerShape = RoundedCornerShape(outerCorner)

    Box(
        modifier = Modifier.size(240.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.30f),
                        primaryColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxRadius
                ),
                radius = maxRadius,
                center = center
            )

            if (status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.CONNECTED) {
                val ringRadius = maxRadius * (0.70f + 0.28f * pulseProgress)
                val ringAlpha = (1f - pulseProgress) * if (status == VpnConnectionStatus.CONNECTING) 0.55f else 0.30f
                drawCircle(
                    color = primaryColor.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            } else {
                val inset = 22.dp.toPx()
                val rectSize = size.minDimension - inset * 2f
                drawRoundRect(
                    color = primaryColor.copy(alpha = 0.20f),
                    topLeft = Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(rectSize, rectSize),
                    cornerRadius = CornerRadius(outerCorner.toPx(), outerCorner.toPx()),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        Box(
            modifier = Modifier
                .size(192.dp)
                .scale(if (status == VpnConnectionStatus.CONNECTED) breatheScale else 1f)
                .onGloballyPositioned { coords ->
                    onButtonBoundsChanged(coords.boundsInRoot())
                }
                .clip(outerShape)
                .background(primaryColor.copy(alpha = 0.14f))
                .border(
                    width = 1.5.dp,
                    color = primaryColor.copy(alpha = 0.42f),
                    shape = outerShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(166.dp)
                    .shadow(
                        elevation = 22.dp,
                        shape = innerShape,
                        ambientColor = primaryColor,
                        spotColor = primaryColor
                    )
                    .clip(innerShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(primaryColor, secondaryColor)
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.28f),
                        shape = innerShape
                    )
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING) {
                        LoadingIndicator(
                            color = Color.White,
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
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when (status) {
                            VpnConnectionStatus.CONNECTED -> "Connected"
                            VpnConnectionStatus.CONNECTING -> "Cancel"
                            VpnConnectionStatus.DISCONNECTING -> "Stopping"
                            VpnConnectionStatus.DISCONNECTED -> "Connect"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveLocationCard(
    selectedSource: SelectedServerSource,
    selectedFreeServer: FreeVpnServer?,
    selectedWireGuardProfile: VpnProfile?,
    tunnelState: VpnTunnelState,
    freeServerCount: Int,
    isLoadingFreeServers: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val borderColor = if (tunnelState.isConnected) {
        VpnColors.ConnectedGreen.copy(alpha = 0.50f)
    } else {
        VpnColors.SurfaceBorder
    }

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
        displayedFreeServer != null -> displayedFreeServer.formattedPing
        selectedSource == SelectedServerSource.SMART_AUTO -> "Auto"
        else -> "—"
    }

    val latencyColor = when {
        selectedSource == SelectedServerSource.WIREGUARD -> VpnColors.AccentCyan
        displayedFreeServer != null -> pingQualityColor(displayedFreeServer.effectivePingMs)
        selectedSource == SelectedServerSource.SMART_AUTO -> VpnColors.AccentCyan
        else -> VpnColors.TextSecondary
    }

    val speedText = when {
        selectedSource == SelectedServerSource.WIREGUARD -> "ChaCha20"
        displayedFreeServer != null -> displayedFreeServer.formattedSpeed
        selectedSource == SelectedServerSource.SMART_AUTO -> "Fastest"
        else -> "—"
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        displayedFreeServer != null -> {
                            Text(
                                text = displayedFreeServer.flagEmoji,
                                fontSize = 24.sp
                            )
                        }
                        selectedSource == SelectedServerSource.SMART_AUTO -> {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = VpnColors.AccentCyan,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        selectedSource == SelectedServerSource.FREE_SERVER -> {
                            Text(text = "🌐", fontSize = 24.sp)
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Default.VpnKey,
                                contentDescription = null,
                                tint = VpnColors.AccentCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    when {
                        displayedFreeServer != null -> {
                            Text(
                                text = displayedFreeServer.countryLong,
                                style = MaterialTheme.typography.titleMedium,
                                color = VpnColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = displayedFreeServer.hostName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VpnColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (selectedSource == SelectedServerSource.SMART_AUTO) {
                                    ProtocolBadge(text = "AUTO")
                                } else {
                                    ProtocolBadge(text = displayedFreeServer.transportProtocol)
                                }
                            }
                        }

                        selectedSource == SelectedServerSource.SMART_AUTO -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Smart Auto",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = VpnColors.TextPrimary
                                )
                                ProtocolBadge(text = "BEST")
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (freeServerCount > 0) {
                                    "$freeServerCount free servers • Auto-switch"
                                } else {
                                    "Fastest & auto-reconnect"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = VpnColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        selectedSource == SelectedServerSource.FREE_SERVER && isLoadingFreeServers -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LoadingIndicator(
                                    color = VpnColors.AccentCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Loading servers...",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = VpnColors.TextPrimary
                                )
                            }
                        }

                        selectedSource == SelectedServerSource.WIREGUARD && selectedWireGuardProfile != null -> {
                            Text(
                                text = selectedWireGuardProfile.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = VpnColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Private WireGuard",
                                style = MaterialTheme.typography.bodySmall,
                                color = VpnColors.TextSecondary
                            )
                        }

                        else -> {
                            Text(
                                text = "Choose a Server",
                                style = MaterialTheme.typography.titleMedium,
                                color = VpnColors.TextPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Change server",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                color = VpnColors.SurfaceBorder.copy(alpha = 0.65f),
                thickness = 0.8.dp
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 11.dp, horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactStatCell(
                    label = "Protocol",
                    value = protocolText,
                    valueColor = VpnColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = VpnColors.SurfaceBorder
                )
                CompactStatCell(
                    label = "Ping",
                    value = latencyText,
                    valueColor = latencyColor,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = VpnColors.SurfaceBorder
                )
                CompactStatCell(
                    label = if (selectedSource == SelectedServerSource.WIREGUARD) "Cipher" else "Speed",
                    value = speedText,
                    valueColor = VpnColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CompactStatCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = VpnColors.TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatusMessageBanner(
    message: String,
    isError: Boolean,
    showTryNextAction: Boolean,
    onTryNext: () -> Unit
) {
    val bgColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    }
    val textColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = bgColor
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isError) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = VpnColors.ErrorRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor
                )
            }
            if (showTryNextAction) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onTryNext,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VpnColors.AccentBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Auto-Find Fastest",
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
        color = VpnColors.AccentBlue.copy(alpha = 0.20f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = VpnColors.AccentCyan,
            fontWeight = FontWeight.Bold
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
    val inactiveColor = VpnColors.SurfaceBorder

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val heights = listOf(6.dp, 10.dp, 14.dp, 18.dp)
        heights.forEachIndexed { index, barHeight ->
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (index < activeBars) activeColor else inactiveColor)
            )
        }
    }
}

fun pingQualityColor(pingMs: Int?): Color {
    return when {
        pingMs == null -> VpnColors.TextSecondary
        pingMs <= 50 -> VpnColors.ConnectedGreen
        pingMs <= 150 -> VpnColors.ConnectingAmber
        else -> VpnColors.ErrorRed
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

@Preview(name = "Expressive Disconnected", showSystemUi = true)
@Composable
private fun FamilyVpnDisconnectedPreview() {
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
    FamilyVpnTheme {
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

@Preview(name = "Expressive Connected", showSystemUi = true)
@Composable
private fun FamilyVpnConnectedPreview() {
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
    FamilyVpnTheme {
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
