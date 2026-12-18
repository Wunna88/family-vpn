package com.family.vpn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class FreeServerSort(val label: String) {
    BEST("Best"),
    PING("Lowest Ping"),
    SPEED("Fastest")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ServerBrowserSheet(
    initialTab: Int,
    stealthCustomServers: List<VlessServer>,
    stealthFreeServers: List<VlessServer>,
    isLoadingStealthServers: Boolean,
    stealthUpdatedLabel: String?,
    freeServers: List<FreeVpnServer>,
    isLoadingFreeServers: Boolean,
    freeServersError: String?,
    lastUpdatedLabel: String?,
    wireGuardProfiles: List<VpnProfile>,
    selectedSource: SelectedServerSource,
    selectedStealthServerId: String?,
    selectedFreeServerId: String?,
    selectedWireGuardName: String?,
    onSelectSmartAuto: () -> Unit,
    onSelectStealthServer: (VlessServer) -> Unit,
    onDeleteCustomStealth: (VlessServer) -> Unit,
    onOpenPasteStealth: () -> Unit,
    onSelectFreeServer: (FreeVpnServer) -> Unit,
    onSelectWireGuardProfile: (VpnProfile) -> Unit,
    onRefreshServers: () -> Unit,
    onImportWireGuard: () -> Unit,
    onPasteWireGuard: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCountryCode by rememberSaveable { mutableStateOf<String?>(null) }
    var sortModeName by rememberSaveable { mutableStateOf(FreeServerSort.BEST.name) }
    val sortMode = remember(sortModeName) {
        FreeServerSort.entries.firstOrNull { it.name == sortModeName } ?: FreeServerSort.BEST
    }

    val countryCounts = remember(freeServers) {
        freeServers
            .groupBy { it.countryShort to it.countryLong }
            .entries
            .sortedByDescending { it.value.size }
            .map { (pair, list) -> Triple(pair.first, pair.second, list.size) }
    }

    val filteredFreeServers = remember(freeServers, searchQuery, selectedCountryCode, sortMode) {
        val query = searchQuery.trim().lowercase()
        val filtered = freeServers.filter { server ->
            val matchesCountry = (selectedCountryCode == null) || (server.countryShort == selectedCountryCode)
            val matchesQuery = query.isEmpty() ||
                server.countryLong.lowercase().contains(query) ||
                server.countryShort.lowercase().contains(query) ||
                server.hostName.lowercase().contains(query) ||
                server.ip.contains(query)
            matchesCountry && matchesQuery
        }

        when (sortMode) {
            FreeServerSort.BEST -> filtered.sortedWith(
                compareByDescending<FreeVpnServer> { it.score }
                    .thenBy { it.effectivePingMs ?: Int.MAX_VALUE }
            )
            FreeServerSort.PING -> filtered.sortedWith(
                compareBy<FreeVpnServer> { it.effectivePingMs ?: Int.MAX_VALUE }
                    .thenByDescending { it.speedBps }
            )
            FreeServerSort.SPEED -> filtered.sortedWith(
                compareByDescending<FreeVpnServer> { it.speedBps }
                    .thenBy { it.effectivePingMs ?: Int.MAX_VALUE }
            )
        }
    }

    val isRefreshingCurrent = isLoadingStealthServers || isLoadingFreeServers
    val totalStealthCount = stealthCustomServers.size + stealthFreeServers.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Select location",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val subtitle = when (selectedTab) {
                        0 -> stealthUpdatedLabel?.let { "VLESS + REALITY • Updated $it" }
                            ?: "Myanmar DPI-bypass stealth relays"
                        1 -> lastUpdatedLabel?.let { "OpenVPN relays • Updated $it" }
                            ?: "VPN Gate backup servers"
                        else -> "Private WireGuard configurations"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (selectedTab != 2) {
                    FilledTonalIconButton(
                        onClick = onRefreshServers,
                        enabled = !isRefreshingCurrent,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        if (isRefreshingCurrent) {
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

            Spacer(modifier = Modifier.height(12.dp))

            // Flat Google Native Pill Segmented Switcher (Stealth / OpenVPN / WireGuard)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SegmentedTabButton(
                        title = "Stealth ($totalStealthCount)",
                        icon = Icons.Default.Shield,
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1.15f)
                    )
                    SegmentedTabButton(
                        title = "OpenVPN (${freeServers.size})",
                        icon = Icons.Default.Public,
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1.05f)
                    )
                    SegmentedTabButton(
                        title = "WG (${wireGuardProfiles.size})",
                        icon = Icons.Default.VpnKey,
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        modifier = Modifier.weight(0.80f)
                    )
                }
            }

            when (selectedTab) {
                0 -> StealthTabContent(
                    customServers = stealthCustomServers,
                    freeServers = stealthFreeServers,
                    isLoading = isLoadingStealthServers,
                    isSmartAutoSelected = selectedSource == SelectedServerSource.SMART_AUTO,
                    selectedStealthServerId = if (selectedSource == SelectedServerSource.STEALTH_SERVER) selectedStealthServerId else null,
                    onSelectSmartAuto = onSelectSmartAuto,
                    onSelectServer = onSelectStealthServer,
                    onDeleteCustomServer = onDeleteCustomStealth,
                    onOpenPasteStealth = onOpenPasteStealth,
                )

                1 -> FreeServersTabContent(
                    freeServers = freeServers,
                    filteredServers = filteredFreeServers,
                    countryCounts = countryCounts,
                    searchQuery = searchQuery,
                    selectedCountryCode = selectedCountryCode,
                    sortMode = sortMode,
                    isLoading = isLoadingFreeServers,
                    errorMessage = freeServersError,
                    isSmartAutoSelected = selectedSource == SelectedServerSource.SMART_AUTO,
                    selectedFreeServerId = if (selectedSource == SelectedServerSource.FREE_SERVER) selectedFreeServerId else null,
                    onSearchQueryChange = { searchQuery = it },
                    onSelectCountryCode = { selectedCountryCode = it },
                    onSelectSortMode = { sortModeName = it.name },
                    onSelectSmartAuto = onSelectSmartAuto,
                    onSelectServer = onSelectFreeServer,
                    onRetry = onRefreshServers
                )

                else -> WireGuardTabContent(
                    profiles = wireGuardProfiles,
                    selectedProfileName = if (selectedSource == SelectedServerSource.WIREGUARD) selectedWireGuardName else null,
                    onSelectProfile = onSelectWireGuardProfile,
                    onImportWireGuard = onImportWireGuard,
                    onPasteWireGuard = onPasteWireGuard
                )
            }
        }
    }
}

@Composable
private fun SegmentedTabButton(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StealthTabContent(
    customServers: List<VlessServer>,
    freeServers: List<VlessServer>,
    isLoading: Boolean,
    isSmartAutoSelected: Boolean,
    selectedStealthServerId: String?,
    onSelectSmartAuto: () -> Unit,
    onSelectServer: (VlessServer) -> Unit,
    onDeleteCustomServer: (VlessServer) -> Unit,
    onOpenPasteStealth: () -> Unit,
) {
    var stealthSearch by rememberSaveable { mutableStateOf("") }

    val filteredFree = remember(freeServers, stealthSearch) {
        val q = stealthSearch.trim().lowercase()
        if (q.isEmpty()) {
            freeServers
        } else {
            freeServers.filter {
                it.name.lowercase().contains(q) ||
                    it.countryHint.lowercase().contains(q) ||
                    it.host.lowercase().contains(q) ||
                    it.sni.lowercase().contains(q)
            }
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 1-Tap Private vless:// / Subscription Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = onOpenPasteStealth,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AddLink,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Paste Private vless:// or Subscription Link",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        OutlinedTextField(
            value = stealthSearch,
            onValueChange = { stealthSearch = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 10.dp),
            placeholder = {
                Text(
                    text = "Search country, host, or SNI",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (stealthSearch.isNotEmpty()) {
                    IconButton(onClick = { stealthSearch = "" }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search"
                        )
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.Transparent
            )
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (isLoading && freeServers.isEmpty() && customServers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Loading VLESS + REALITY servers...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "stealth_smart_auto") {
                    SmartAutoBanner(
                        isSelected = isSmartAutoSelected,
                        serverCount = customServers.size + freeServers.size,
                        subtitleOverride = "Tests REALITY servers live & picks fastest for Myanmar",
                        onClick = onSelectSmartAuto
                    )
                }

                if (customServers.isNotEmpty()) {
                    item(key = "custom_header") {
                        Text(
                            text = "Private Links (${customServers.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                        )
                    }
                    items(customServers, key = { "custom_${it.id}" }) { server ->
                        StealthServerRow(
                            server = server,
                            isSelected = server.id == selectedStealthServerId,
                            onDelete = { onDeleteCustomServer(server) },
                            onClick = { onSelectServer(server) }
                        )
                    }
                }

                if (filteredFree.isNotEmpty()) {
                    item(key = "free_stealth_header") {
                        Text(
                            text = "Free REALITY Relays (${filteredFree.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                        )
                    }
                    items(filteredFree, key = { "free_${it.id}" }) { server ->
                        StealthServerRow(
                            server = server,
                            isSelected = server.id == selectedStealthServerId,
                            onDelete = null,
                            onClick = { onSelectServer(server) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StealthServerRow(
    server: VlessServer,
    isSelected: Boolean,
    onDelete: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = if (server.isCustom) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = server.flagEmoji,
                        fontSize = 20.sp
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    ProtocolBadge(server.securityBadge)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${server.host}:${server.port} • ${server.sni}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (server.measuredDelayMs != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    SignalBars(pingMs = server.measuredDelayMs)
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = server.formattedPing,
                        style = MaterialTheme.typography.labelSmall,
                        color = pingQualityColor(server.measuredDelayMs)
                    )
                }
            }

            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Remove link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (isSelected) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FreeServersTabContent(
    freeServers: List<FreeVpnServer>,
    filteredServers: List<FreeVpnServer>,
    countryCounts: List<Triple<String, String, Int>>,
    searchQuery: String,
    selectedCountryCode: String?,
    sortMode: FreeServerSort,
    isLoading: Boolean,
    errorMessage: String?,
    isSmartAutoSelected: Boolean,
    selectedFreeServerId: String?,
    onSearchQueryChange: (String) -> Unit,
    onSelectCountryCode: (String?) -> Unit,
    onSelectSortMode: (FreeServerSort) -> Unit,
    onSelectSmartAuto: () -> Unit,
    onSelectServer: (FreeVpnServer) -> Unit,
    onRetry: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = {
                Text(
                    text = "Search country, host, or IP",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search"
                        )
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.Transparent
            )
        )

        if (countryCounts.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedCountryCode == null,
                        onClick = { onSelectCountryCode(null) },
                        label = { Text("All (${freeServers.size})") }
                    )
                }
                items(countryCounts, key = { it.first }) { (code, countryName, count) ->
                    val isSelected = selectedCountryCode == code
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onSelectCountryCode(if (isSelected) null else code)
                        },
                        label = { Text("${countryCodeToFlag(code)} $countryName ($count)") }
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Sort",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FreeServerSort.entries.forEach { mode ->
                FilterChip(
                    selected = sortMode == mode,
                    onClick = { onSelectSortMode(mode) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        when {
            isLoading && freeServers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LoadingIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Fetching OpenVPN servers...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            errorMessage != null && freeServers.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Couldn't load OpenVPN servers",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onRetry,
                        shape = CircleShape
                    ) {
                        Text("Try again")
                    }
                }
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "smart_auto_banner") {
                        SmartAutoBanner(
                            isSelected = isSmartAutoSelected,
                            serverCount = freeServers.size,
                            subtitleOverride = null,
                            onClick = onSelectSmartAuto
                        )
                    }

                    if (filteredServers.isEmpty()) {
                        item(key = "empty_search") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No servers match your filter.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredServers, key = { it.id }) { server ->
                            FreeServerRow(
                                server = server,
                                isSelected = server.id == selectedFreeServerId,
                                onClick = { onSelectServer(server) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartAutoBanner(
    isSelected: Boolean,
    serverCount: Int,
    subtitleOverride: String?,
    onClick: () -> Unit,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Smart Auto (Recommended)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitleOverride ?: if (serverCount > 0) {
                        "Tests $serverCount servers & auto-switches if dropped"
                    } else {
                        "Finds the fastest reachable server automatically"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2
                )
            }

            if (isSelected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun FreeServerRow(
    server: FreeVpnServer,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = server.flagEmoji,
                        fontSize = 20.sp
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.countryLong,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    ProtocolBadge(server.transportProtocol)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${server.hostName} • ${server.formattedSpeed} • ${server.sessions} users",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                SignalBars(pingMs = server.effectivePingMs)
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = server.formattedPing,
                    style = MaterialTheme.typography.labelSmall,
                    color = pingQualityColor(server.effectivePingMs)
                )
            }

            if (isSelected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun WireGuardTabContent(
    profiles: List<VpnProfile>,
    selectedProfileName: String?,
    onSelectProfile: (VpnProfile) -> Unit,
    onImportWireGuard: () -> Unit,
    onPasteWireGuard: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = onImportWireGuard,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Default.FileOpen,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import .conf")
            }

            OutlinedButton(
                onClick = onPasteWireGuard,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Default.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Paste Config")
            }
        }

        if (profiles.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "No private WireGuard configs yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Import a .conf file or paste your private WireGuard config, or switch to the Stealth tab for Myanmar DPI-bypass VLESS + REALITY servers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(profiles, key = { it.name }) { profile ->
                    val isSelected = profile.name == selectedProfileName
                    Surface(
                        onClick = { onSelectProfile(profile) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.VpnKey,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (profile.isBuiltIn) "Built-in WireGuard profile" else "Custom WireGuard config",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
