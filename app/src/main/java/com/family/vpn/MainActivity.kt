package com.family.vpn

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.filled.ContentPaste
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
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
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
    val vlessRepo = remember { app.vlessRepository }
    val vpnController = remember { app.vpnController }
    val scope = rememberCoroutineScope()

    val tunnelState by vpnController.state.collectAsState()
    val freeServers by vpnGateRepo.servers.collectAsState()
    val freeServersUpdatedAt by vpnGateRepo.updatedAtMillis.collectAsState()
    val stealthFreeServers by vlessRepo.freeServers.collectAsState()
    val stealthCustomServers by vlessRepo.customServers.collectAsState()
    val stealthUpdatedAt by vlessRepo.updatedAtMillis.collectAsState()

    val allStealthServers = remember(stealthCustomServers, stealthFreeServers) {
        stealthCustomServers + stealthFreeServers
    }

    var wireGuardProfiles by remember { mutableStateOf(configManager.getProfiles()) }
    var selectedWireGuardName by remember { mutableStateOf(configManager.getSelectedProfileName()) }
    var selectedSource by remember { mutableStateOf(configManager.getSelectedSource()) }
    var selectedStealthServerId by remember { mutableStateOf(configManager.getSelectedStealthServerId()) }
    var selectedFreeServerId by remember { mutableStateOf(configManager.getSelectedFreeServerId()) }

    var isLoadingFreeServers by remember { mutableStateOf(false) }
    var isLoadingStealthServers by remember { mutableStateOf(false) }
    var freeServersError by remember { mutableStateOf<String?>(null) }

    var showServerBrowser by rememberSaveable { mutableStateOf(false) }
    var serverBrowserInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var showStartGuide by rememberSaveable { mutableStateOf(configManager.shouldShowStartGuide()) }
    var localStatusMessage by remember { mutableStateOf<String?>(null) }
    var showPasteWireGuardDialog by rememberSaveable { mutableStateOf(false) }
    var showPasteStealthDialog by rememberSaveable { mutableStateOf(false) }
    var pendingConnectAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askedNotificationPermission by remember { mutableStateOf(false) }

    val selectedStealthServer = remember(allStealthServers, selectedStealthServerId) {
        allStealthServers.firstOrNull { it.id == selectedStealthServerId }
            ?: allStealthServers.firstOrNull()
    }

    val selectedFreeServer = remember(freeServers, selectedFreeServerId) {
        freeServers.firstOrNull { it.id == selectedFreeServerId } ?: freeServers.firstOrNull()
    }

    val selectedWireGuardProfile = remember(wireGuardProfiles, selectedWireGuardName) {
        wireGuardProfiles.firstOrNull { it.name == selectedWireGuardName }
            ?: wireGuardProfiles.firstOrNull()
    }

    fun refreshAllServers(showFeedback: Boolean = false) {
        if (isLoadingStealthServers && isLoadingFreeServers) return
        scope.launch {
            isLoadingStealthServers = true
            isLoadingFreeServers = true
            freeServersError = null
            var stealthCount = 0
            var ovpnCount = 0

            val stealthJob = launch {
                try {
                    val fresh = vlessRepo.fetchLiveFreeServers()
                    stealthCount = fresh.size
                } catch (_: Exception) {
                    // Offline seed/cache remains usable
                } finally {
                    isLoadingStealthServers = false
                }
            }

            val ovpnJob = launch {
                try {
                    val result = vpnGateRepo.fetchLiveServers()
                    ovpnCount = result.servers.size
                    if (selectedFreeServerId == null || result.servers.none { it.id == selectedFreeServerId }) {
                        result.servers.firstOrNull()?.let { first ->
                            selectedFreeServerId = first.id
                        }
                    }
                } catch (e: Exception) {
                    freeServersError = e.localizedMessage ?: "Could not reach VPN Gate right now."
                } finally {
                    isLoadingFreeServers = false
                }
            }

            stealthJob.join()
            ovpnJob.join()

            if (showFeedback) {
                localStatusMessage = when {
                    stealthCount > 0 && ovpnCount > 0 ->
                        "Updated $stealthCount Stealth + $ovpnCount OpenVPN servers."
                    stealthCount > 0 ->
                        "Updated $stealthCount Stealth (REALITY) servers."
                    ovpnCount > 0 ->
                        "Updated $ovpnCount OpenVPN servers."
                    allStealthServers.isNotEmpty() || freeServers.isNotEmpty() ->
                        "Using saved servers. Live list updates once connected."
                    else ->
                        freeServersError ?: "Check your internet connection and try again."
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        vpnController.syncInitialState()
        val loadedStealth = withContext(Dispatchers.IO) { vlessRepo.loadInitialServers() }
        val loadedOvpn = withContext(Dispatchers.IO) { vpnGateRepo.loadCachedOrSeedServers() }
        if (loadedOvpn != null) {
            if (selectedFreeServerId == null || loadedOvpn.servers.none { it.id == selectedFreeServerId }) {
                selectedFreeServerId = loadedOvpn.servers.firstOrNull()?.id
            }
        }
        val shouldRefresh = loadedStealth.isEmpty() ||
            vlessRepo.isCacheStale(vlessRepo.updatedAtMillis.value) ||
            loadedOvpn == null ||
            vpnGateRepo.isCacheStale(loadedOvpn.updatedAtMillis)
        if (shouldRefresh) {
            refreshAllServers(showFeedback = false)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        pendingConnectAction?.invoke()
        pendingConnectAction = null
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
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
            vpnController.connectSmartAuto(
                stealthServers = allStealthServers.takeIf { it.isNotEmpty() },
                openVpnServers = freeServers.takeIf { it.isNotEmpty() }
            )
        }
    }

    fun connectSelectedServer() {
        when (selectedSource) {
            SelectedServerSource.SMART_AUTO -> startSmartAutoConnect()

            SelectedServerSource.STEALTH_SERVER -> {
                val target = selectedStealthServer
                if (target == null) {
                    startSmartAutoConnect()
                    return
                }
                configManager.setSelectedStealthServerId(target.id)
                selectedStealthServerId = target.id
                executeWithVpnPermission {
                    vpnController.connectStealthServer(target)
                }
            }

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

    fun tryNextFastestServer() {
        selectedSource = SelectedServerSource.SMART_AUTO
        configManager.setSmartAutoSelected()
        startSmartAutoConnect()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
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

    val stealthUpdatedLabel = stealthUpdatedAt?.let { timestamp ->
        DateUtils.getRelativeTimeSpanString(
            timestamp,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    } ?: if (stealthFreeServers.isNotEmpty()) "built-in seed list" else null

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
            selectedStealthServer = selectedStealthServer,
            selectedFreeServer = selectedFreeServer,
            selectedWireGuardProfile = selectedWireGuardProfile,
            stealthServerCount = allStealthServers.size,
            freeServerCount = freeServers.size,
            isLoadingServers = isLoadingStealthServers || isLoadingFreeServers,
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
            onRefreshServers = { refreshAllServers(showFeedback = true) },
            onOpenGuide = { showStartGuide = true },
            onTryNextFastest = { tryNextFastestServer() },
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
            stealthCustomServers = stealthCustomServers,
            stealthFreeServers = stealthFreeServers,
            isLoadingStealthServers = isLoadingStealthServers,
            stealthUpdatedLabel = stealthUpdatedLabel,
            freeServers = freeServers,
            isLoadingFreeServers = isLoadingFreeServers,
            freeServersError = freeServersError,
            lastUpdatedLabel = lastUpdatedLabel,
            wireGuardProfiles = wireGuardProfiles,
            selectedSource = selectedSource,
            selectedStealthServerId = selectedStealthServer?.id,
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
            onSelectStealthServer = { server ->
                selectedSource = SelectedServerSource.STEALTH_SERVER
                selectedStealthServerId = server.id
                configManager.setSelectedStealthServerId(server.id)
                showServerBrowser = false
                if (tunnelState.isConnected || tunnelState.status == VpnConnectionStatus.CONNECTING) {
                    executeWithVpnPermission {
                        vpnController.connectStealthServer(server)
                    }
                } else {
                    localStatusMessage = null
                }
            },
            onDeleteCustomStealth = { server ->
                vlessRepo.removeCustomServer(server.id)
                if (selectedStealthServerId == server.id) {
                    selectedStealthServerId = null
                    selectedSource = SelectedServerSource.SMART_AUTO
                    configManager.setSmartAutoSelected()
                }
            },
            onOpenPasteStealth = {
                showServerBrowser = false
                showPasteStealthDialog = true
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
            onRefreshServers = { refreshAllServers(showFeedback = false) },
            onImportWireGuard = { launchWireGuardFilePicker() },
            onPasteWireGuard = {
                showServerBrowser = false
                showPasteWireGuardDialog = true
            },
            onDismiss = { showServerBrowser = false }
        )
    }

    if (showPasteStealthDialog) {
        var text by remember { mutableStateOf("") }
        var isImporting by remember { mutableStateOf(false) }
        var importError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isImporting) showPasteStealthDialog = false },
            shape = MaterialTheme.shapes.large,
            title = {
                Text(
                    text = "Add Stealth Link",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Paste a private vless:// (REALITY/TLS), trojan://, or https:// subscription link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = {
                            val clipManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = clipManager?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clipText.isNotBlank()) {
                                text = clipText
                                importError = null
                            } else {
                                importError = "Clipboard is empty."
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paste from Clipboard")
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            importError = null
                        },
                        placeholder = { Text("vless://... or https://...") },
                        minLines = 3,
                        maxLines = 6,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (importError != null) {
                        Text(
                            text = importError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    enabled = !isImporting && text.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isImporting = true
                            importError = null
                            try {
                                val added = vlessRepo.importCustomInput(text)
                                val first = added.first()
                                selectedStealthServerId = first.id
                                selectedSource = SelectedServerSource.STEALTH_SERVER
                                configManager.setSelectedStealthServerId(first.id)
                                localStatusMessage = "Added ${added.size} Stealth link(s). Tap Connect!"
                                showPasteStealthDialog = false
                            } catch (e: Exception) {
                                importError = e.localizedMessage ?: "Invalid Stealth link."
                            } finally {
                                isImporting = false
                            }
                        }
                    }
                ) {
                    Text(if (isImporting) "Saving..." else "Save & Select")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isImporting,
                    onClick = { showPasteStealthDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPasteWireGuardDialog) {
        var text by remember { mutableStateOf(configManager.getSelectedConfigText().orEmpty()) }
        AlertDialog(
            onDismissRequest = { showPasteWireGuardDialog = false },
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
                                showPasteWireGuardDialog = false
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
                TextButton(onClick = { showPasteWireGuardDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private class MorphPolygonShape(
    private val morph: Morph,
    private val progress: Float,
    private val rotationDegrees: Float = 0f,
) : Shape {
    private val matrix = Matrix()

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = morph.toPath(progress.coerceIn(0f, 1f))
        matrix.reset()
        if (rotationDegrees != 0f) {
            matrix.postRotate(rotationDegrees, 0.5f, 0.5f)
        }
        matrix.postScale(size.width, size.height)
        path.transform(matrix)
        return Outline.Generic(path.asComposePath())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FamilyVpnScreenContent(
    tunnelState: VpnTunnelState,
    selectedSource: SelectedServerSource,
    selectedStealthServer: VlessServer?,
    selectedFreeServer: FreeVpnServer?,
    selectedWireGuardProfile: VpnProfile?,
    stealthServerCount: Int,
    freeServerCount: Int,
    isLoadingServers: Boolean,
    localStatusMessage: String?,
    onTogglePower: () -> Unit,
    onOpenServerBrowser: (Int) -> Unit,
    onRefreshServers: () -> Unit,
    onOpenGuide: () -> Unit,
    onTryNextFastest: () -> Unit,
    onTargetBoundsChanged: (WalkthroughTarget, Rect) -> Unit = { _, _ -> },
) {
    val statusColors = LocalVpnStatusColors.current
    val haptics = LocalHapticFeedback.current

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

    val screenBackground by animateColorAsState(
        targetValue = if (tunnelState.isConnected) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "screenBackground"
    )

    val brandBadgeContainer by animateColorAsState(
        targetValue = if (tunnelState.isConnected) {
            statusColors.connectedContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "brandBadgeBg"
    )
    val brandBadgeContent by animateColorAsState(
        targetValue = if (tunnelState.isConnected) {
            statusColors.onConnectedContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "brandBadgeFg"
    )

    val displayedMessage = tunnelState.errorMessage ?: localStatusMessage
    val showTryNextAction = tunnelState.errorMessage != null &&
        selectedSource != SelectedServerSource.WIREGUARD &&
        (stealthServerCount > 0 || freeServerCount > 0) &&
        !tunnelState.isConnected &&
        !tunnelState.isBusy

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = screenBackground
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
                            modifier = Modifier.size(38.dp),
                            shape = CircleShape,
                            color = brandBadgeContainer,
                            contentColor = brandBadgeContent
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                AnimatedContent(
                                    targetState = tunnelState.isConnected,
                                    transitionSpec = {
                                        (fadeIn() + scaleIn(initialScale = 0.8f)) togetherWith
                                            (fadeOut() + scaleOut(targetScale = 0.8f))
                                    },
                                    label = "brandIconAnim"
                                ) { connected ->
                                    Icon(
                                        imageVector = if (connected) Icons.Default.GppGood else Icons.Default.Shield,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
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
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRefreshServers()
                            },
                            enabled = !isLoadingServers,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.onGloballyPositioned { coords ->
                                onTargetBoundsChanged(WalkthroughTarget.REFRESH_BUTTON, coords.boundsInRoot())
                            }
                        ) {
                            if (isLoadingServers) {
                                LoadingIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh servers",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Lively Flat Center Hero
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 18.dp)
                ) {
                    NativeStatusPill(
                        status = tunnelState.status,
                        isReconnecting = tunnelState.isReconnecting
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    val headlineState = when {
                        tunnelState.isConnected -> "timer"
                        tunnelState.status == VpnConnectionStatus.CONNECTING && tunnelState.isReconnecting -> "Reconnecting"
                        tunnelState.status == VpnConnectionStatus.CONNECTING -> "Connecting"
                        tunnelState.status == VpnConnectionStatus.DISCONNECTING -> "Disconnecting"
                        else -> "Not connected"
                    }

                    AnimatedContent(
                        targetState = headlineState,
                        transitionSpec = {
                            (fadeIn(tween(220)) + slideInVertically { it / 4 }) togetherWith
                                (fadeOut(tween(150)) + slideOutVertically { -it / 4 })
                        },
                        label = "headlineTransition"
                    ) { state ->
                        Text(
                            text = if (state == "timer") formatDuration(elapsedSeconds) else state,
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val subtitleText = when {
                        tunnelState.isConnected ->
                            tunnelState.activeServerName ?: "Your connection is protected"
                        tunnelState.status == VpnConnectionStatus.CONNECTING ->
                            tunnelState.statusDetail ?: "Finding fastest Stealth server..."
                        tunnelState.status == VpnConnectionStatus.DISCONNECTING ->
                            "Closing VPN tunnel..."
                        selectedSource == SelectedServerSource.SMART_AUTO ->
                            "Stealth REALITY • Picks fastest server for Myanmar"
                        else ->
                            "Tap the button below to connect"
                    }

                    AnimatedContent(
                        targetState = subtitleText,
                        transitionSpec = {
                            fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                        },
                        label = "subtitleTransition"
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (tunnelState.isConnected) {
                                statusColors.connectedAccent
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(28.dp))

                    NativeLivelyPowerButton(
                        status = tunnelState.status,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTogglePower()
                        },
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
                            onTryNext = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTryNextFastest()
                            }
                        )
                    }

                    NativeLocationCard(
                        selectedSource = selectedSource,
                        selectedStealthServer = selectedStealthServer,
                        selectedFreeServer = selectedFreeServer,
                        selectedWireGuardProfile = selectedWireGuardProfile,
                        tunnelState = tunnelState,
                        stealthServerCount = stealthServerCount,
                        freeServerCount = freeServerCount,
                        isLoadingServers = isLoadingServers,
                        modifier = Modifier.onGloballyPositioned { coords ->
                            onTargetBoundsChanged(WalkthroughTarget.SERVER_CARD, coords.boundsInRoot())
                        },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val tab = when (selectedSource) {
                                SelectedServerSource.SMART_AUTO,
                                SelectedServerSource.STEALTH_SERVER -> 0
                                SelectedServerSource.FREE_SERVER -> 1
                                SelectedServerSource.WIREGUARD -> 2
                            }
                            onOpenServerBrowser(tab)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeStatusPill(
    status: VpnConnectionStatus,
    isReconnecting: Boolean,
) {
    val statusColors = LocalVpnStatusColors.current

    val containerColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> statusColors.connectedContainer
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> statusColors.connectingContainer
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pillContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> statusColors.onConnectedContainer
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> statusColors.onConnectingContainer
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pillContent"
    )
    val dotColor by animateColorAsState(
        targetValue = when (status) {
            VpnConnectionStatus.CONNECTED -> statusColors.connectedAccent
            VpnConnectionStatus.CONNECTING,
            VpnConnectionStatus.DISCONNECTING -> statusColors.connectingAccent
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.outline
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pillDot"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "liveDot")
    val dotScale by infiniteTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status == VpnConnectionStatus.CONNECTING) 650 else 1500,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotScale"
    )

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
                    .graphicsLayer {
                        val s = if (status != VpnConnectionStatus.DISCONNECTED) dotScale else 1f
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(dotColor)
            )
            AnimatedContent(
                targetState = label,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                },
                label = "pillLabel"
            ) { currentLabel ->
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeLivelyPowerButton(
    status: VpnConnectionStatus,
    onClick: () -> Unit,
    onButtonBoundsChanged: (Rect) -> Unit = {},
) {
    val statusColors = LocalVpnStatusColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val idleSquircle = remember {
        RoundedPolygon.rectangle(
            width = 1f,
            height = 1f,
            rounding = CornerRounding(radius = 0.28f, smoothing = 0.6f)
        ).normalized()
    }
    val connectingCookie = remember {
        RoundedPolygon.star(
            numVerticesPerRadius = 10,
            radius = 1f,
            innerRadius = 0.85f,
            rounding = CornerRounding(radius = 0.28f)
        ).normalized()
    }
    val connectedSeal = remember {
        RoundedPolygon.star(
            numVerticesPerRadius = 12,
            radius = 1f,
            innerRadius = 0.90f,
            rounding = CornerRounding(radius = 0.35f)
        ).normalized()
    }

    val morphIdleToConnecting = remember { Morph(idleSquircle, connectingCookie) }
    val morphIdleToConnected = remember { Morph(idleSquircle, connectedSeal) }

    val activeMorph = if (status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING) {
        morphIdleToConnecting
    } else {
        morphIdleToConnected
    }

    val morphProgress by animateFloatAsState(
        targetValue = if (status == VpnConnectionStatus.DISCONNECTED) 0f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "polygonMorph"
    )

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pressScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "livelyMotion")
    val slowSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 20000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "slowSpin"
    )
    val connectingSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "connectingSpin"
    )
    val flatPulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flatPulseScale"
    )

    val rotationDegrees = when (status) {
        VpnConnectionStatus.CONNECTED -> slowSpin
        VpnConnectionStatus.CONNECTING,
        VpnConnectionStatus.DISCONNECTING -> connectingSpin
        VpnConnectionStatus.DISCONNECTED -> 0f
    }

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

    val animatedShape = MorphPolygonShape(
        morph = activeMorph,
        progress = morphProgress,
        rotationDegrees = rotationDegrees
    )

    Box(
        modifier = Modifier.size(212.dp),
        contentAlignment = Alignment.Center
    ) {
        if (status == VpnConnectionStatus.CONNECTING || status == VpnConnectionStatus.DISCONNECTING) {
            Box(
                modifier = Modifier
                    .size(188.dp)
                    .graphicsLayer {
                        scaleX = flatPulseScale
                        scaleY = flatPulseScale
                    }
                    .clip(CircleShape)
                    .background(statusColors.connectingContainer.copy(alpha = 0.45f))
            )
        }

        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier = Modifier
                .size(186.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .onGloballyPositioned { coords ->
                    onButtonBoundsChanged(coords.boundsInRoot())
                },
            shape = animatedShape,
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
                AnimatedContent(
                    targetState = status,
                    transitionSpec = {
                        (fadeIn(tween(200)) + scaleIn(initialScale = 0.85f)) togetherWith
                            (fadeOut(tween(150)) + scaleOut(targetScale = 0.85f))
                    },
                    label = "powerIconAnim"
                ) { currentStatus ->
                    if (currentStatus == VpnConnectionStatus.CONNECTING ||
                        currentStatus == VpnConnectionStatus.DISCONNECTING
                    ) {
                        LoadingIndicator(
                            color = contentColor,
                            modifier = Modifier.size(52.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (currentStatus == VpnConnectionStatus.CONNECTED) {
                                Icons.Default.GppGood
                            } else {
                                Icons.Default.PowerSettingsNew
                            },
                            contentDescription = null,
                            modifier = Modifier.size(48.dp)
                        )
                    }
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NativeLocationCard(
    selectedSource: SelectedServerSource,
    selectedStealthServer: VlessServer?,
    selectedFreeServer: FreeVpnServer?,
    selectedWireGuardProfile: VpnProfile?,
    tunnelState: VpnTunnelState,
    stealthServerCount: Int,
    freeServerCount: Int,
    isLoadingServers: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val activeStealth = when {
        tunnelState.activeStealthServer != null && selectedSource != SelectedServerSource.WIREGUARD ->
            tunnelState.activeStealthServer
        selectedSource == SelectedServerSource.STEALTH_SERVER -> selectedStealthServer
        else -> null
    }

    val activeFree = when {
        tunnelState.activeFreeServer != null && selectedSource != SelectedServerSource.WIREGUARD ->
            tunnelState.activeFreeServer
        selectedSource == SelectedServerSource.FREE_SERVER -> selectedFreeServer
        else -> null
    }

    val protocolText = when {
        tunnelState.activeProtocol == VpnProtocol.VLESS_REALITY ->
            activeStealth?.securityBadge ?: "REALITY"
        tunnelState.activeProtocol == VpnProtocol.OPENVPN -> "OpenVPN"
        tunnelState.activeProtocol == VpnProtocol.WIREGUARD -> "WireGuard"
        selectedSource == SelectedServerSource.WIREGUARD -> "WireGuard"
        selectedSource == SelectedServerSource.FREE_SERVER -> "OpenVPN"
        selectedSource == SelectedServerSource.STEALTH_SERVER ->
            activeStealth?.securityBadge ?: "REALITY"
        else -> "REALITY"
    }

    val activePingMs: Int? = when {
        selectedSource == SelectedServerSource.WIREGUARD -> null
        activeStealth?.measuredDelayMs != null -> activeStealth.measuredDelayMs
        activeFree?.effectivePingMs != null -> activeFree.effectivePingMs
        else -> null
    }

    val latencyText = when {
        selectedSource == SelectedServerSource.WIREGUARD -> "Direct"
        activePingMs != null -> "$activePingMs ms"
        selectedSource == SelectedServerSource.SMART_AUTO -> "Auto"
        else -> "—"
    }

    val modeOrSpeedText = when {
        selectedSource == SelectedServerSource.SMART_AUTO -> "DPI Bypass"
        activeStealth != null -> if (activeStealth.isCustom) "Private" else "Stealth"
        activeFree != null -> activeFree.formattedSpeed
        else -> "Private"
    }

    val cardColor by animateColorAsState(
        targetValue = if (tunnelState.isConnected) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "locationCardBg"
    )

    val titleText = when {
        selectedSource == SelectedServerSource.WIREGUARD ->
            selectedWireGuardProfile?.name ?: "Private WireGuard"
        selectedSource == SelectedServerSource.SMART_AUTO && activeStealth != null ->
            "Smart Auto • ${activeStealth.countryHint}"
        selectedSource == SelectedServerSource.SMART_AUTO && activeFree != null ->
            "Smart Auto • ${activeFree.countryLong}"
        selectedSource == SelectedServerSource.SMART_AUTO ->
            "Smart Auto (Stealth)"
        activeStealth != null ->
            activeStealth.name
        activeFree != null ->
            activeFree.countryLong
        isLoadingServers ->
            "Loading servers..."
        else ->
            "Choose location"
    }

    val subtitleText = when {
        selectedSource == SelectedServerSource.WIREGUARD ->
            "Private WireGuard config"
        selectedSource == SelectedServerSource.SMART_AUTO && activeStealth != null ->
            "${activeStealth.host} • VLESS ${activeStealth.securityBadge}"
        selectedSource == SelectedServerSource.SMART_AUTO && activeFree != null ->
            "${activeFree.hostName} • Auto-reconnect"
        selectedSource == SelectedServerSource.SMART_AUTO -> {
            val total = stealthServerCount + freeServerCount
            if (total > 0) "$stealthServerCount Stealth + $freeServerCount backup relays"
            else "Tests & picks fastest Stealth server"
        }
        activeStealth != null ->
            "${activeStealth.host}:${activeStealth.port} • ${activeStealth.sni}"
        activeFree != null ->
            "${activeFree.hostName} • ${activeFree.transportProtocol}"
        else ->
            "Tap to browse Stealth or paste vless://"
    }

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cardColor,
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
                        selectedSource == SelectedServerSource.SMART_AUTO && activeStealth == null && activeFree == null ->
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
                            activeStealth != null -> {
                                Text(
                                    text = activeStealth.flagEmoji,
                                    fontSize = 24.sp
                                )
                            }
                            activeFree != null -> {
                                Text(
                                    text = activeFree.flagEmoji,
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
                    AnimatedContent(
                        targetState = titleText,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "locationTitle"
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = subtitleText,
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
                    if (activePingMs != null) {
                        SignalBars(
                            pingMs = activePingMs,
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
                    label = if (selectedSource == SelectedServerSource.FREE_SERVER) "Speed" else "Mode",
                    value = modeOrSpeedText,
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
    modifier: Modifier = Modifier,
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
    onTryNext: () -> Unit,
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
                        text = "Auto-find fastest Stealth",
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
    modifier: Modifier = Modifier,
) {
    val activeBars = when {
        pingMs == null -> 1
        pingMs <= 80 -> 4
        pingMs <= 200 -> 3
        pingMs <= 450 -> 2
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
        pingMs <= 180 -> statusColors.signalGood
        pingMs <= 450 -> statusColors.signalMedium
        else -> statusColors.signalWeak
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

@Preview(name = "Stealth Smart Auto (Light)", showSystemUi = true)
@Composable
private fun FamilyVpnWallpaperLightPreview() {
    val warmWallpaperScheme = lightColorScheme(
        primary = Color(0xFF9C413B),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDAD6),
        onPrimaryContainer = Color(0xFF410002),
        secondary = Color(0xFF775652),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFDAD6),
        onSecondaryContainer = Color(0xFF2C1512),
        tertiary = Color(0xFF715B2E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFDDFA6),
        onTertiaryContainer = Color(0xFF261900),
        surface = Color(0xFFFFF8F7),
        onSurface = Color(0xFF231918),
        onSurfaceVariant = Color(0xFF534341),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFFFF0EE),
        surfaceContainer = Color(0xFFFCEAE7),
        surfaceContainerHigh = Color(0xFFF6E4E1),
        outline = Color(0xFF857371),
        outlineVariant = Color(0xFFD8C2BF)
    )
    FamilyVpnTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = warmWallpaperScheme) {
        FamilyVpnScreenContent(
            tunnelState = VpnTunnelState(status = VpnConnectionStatus.DISCONNECTED),
            selectedSource = SelectedServerSource.SMART_AUTO,
            selectedStealthServer = null,
            selectedFreeServer = null,
            selectedWireGuardProfile = null,
            stealthServerCount = 80,
            freeServerCount = 97,
            isLoadingServers = false,
            localStatusMessage = null,
            onTogglePower = {},
            onOpenServerBrowser = {},
            onRefreshServers = {},
            onOpenGuide = {},
            onTryNextFastest = {}
        )
    }
}

@Preview(name = "Stealth Connected (Dark)", showSystemUi = true)
@Composable
private fun FamilyVpnDarkConnectedPreview() {
    val sampleStealth = VlessServer(
        id = "vless-1.2.3.4-443-abc",
        protocol = "vless",
        name = "Singapore Stealth",
        flagEmoji = "🇸🇬",
        countryHint = "Singapore",
        host = "sg-relay.example.net",
        port = 443,
        credential = "00000000-0000-0000-0000-000000000000",
        security = "reality",
        sni = "www.microsoft.com",
        publicKey = "demoKey",
        shortId = "abcd",
        spiderX = "/",
        fingerprint = "chrome",
        flow = "xtls-rprx-vision",
        network = "tcp",
        path = "/",
        headerHost = "",
        serviceName = "",
        alpn = emptyList(),
        allowInsecure = false,
        encryption = "none",
        rawUri = "",
        measuredDelayMs = 68,
    )
    FamilyVpnTheme(darkTheme = true, dynamicColor = false) {
        FamilyVpnScreenContent(
            tunnelState = VpnTunnelState(
                status = VpnConnectionStatus.CONNECTED,
                activeProtocol = VpnProtocol.VLESS_REALITY,
                activeServerName = sampleStealth.displayName,
                activeStealthServer = sampleStealth,
                isAutoSelected = true,
                connectedSinceMillis = System.currentTimeMillis() - 872_000L
            ),
            selectedSource = SelectedServerSource.SMART_AUTO,
            selectedStealthServer = sampleStealth,
            selectedFreeServer = null,
            selectedWireGuardProfile = null,
            stealthServerCount = 80,
            freeServerCount = 97,
            isLoadingServers = false,
            localStatusMessage = null,
            onTogglePower = {},
            onOpenServerBrowser = {},
            onRefreshServers = {},
            onOpenGuide = {},
            onTryNextFastest = {}
        )
    }
}
