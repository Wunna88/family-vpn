package com.family.vpn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.family.vpn.ui.theme.VpnColors

enum class FreeServerSort(val label: String) {
    BEST("Best"),
    PING("Lowest Ping"),
    SPEED("Fastest")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ServerBrowserSheet(
    initialTab: Int,
    freeServers: List<FreeVpnServer>,
    isLoadingFreeServers: Boolean,
    freeServersError: String?,
    lastUpdatedLabel: String?,
    wireGuardProfiles: List<VpnProfile>,
    selectedSource: SelectedServerSource,
    selectedFreeServerId: String?,
    selectedWireGuardName: String?,
    onSelectSmartAuto: () -> Unit,
    onSelectFreeServer: (FreeVpnServer) -> Unit,
    onSelectWireGuardProfile: (VpnProfile) -> Unit,
    onRefreshFreeServers: () -> Unit,
    onImportWireGuard: () -> Unit,
    onPasteWireGuard: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCountryCode by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(FreeServerSort.BEST) }

    val countryCounts = remember(freeServers) {
        freeServers
            .groupBy { it.countryShort to it.countryLong }
            .entries
            .sortedByDescending { it.value.size }
            .map { (pair, list) ->
                Triple(pair.first, pair.second, list.size)
            }
    }

    val filteredFreeServers = remember(freeServers, searchQuery, selectedCountryCode, sortMode) {
        val query = searchQuery.trim().lowercase()
        val filtered = freeServers.filter { server ->
            val matchesCountry = selectedCountryCode == null || server.countryShort == selectedCountryCode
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = VpnColors.BackgroundDeep,
        contentColor = VpnColors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = 0.65f)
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
                Column {
                    Text(
                        text = "Select Location",
                        style = MaterialTheme.typography.titleLarge,
                        color = VpnColors.TextPrimary
                    )
                    if (lastUpdatedLabel != null && selectedTab == 0) {
                        Text(
                            text = "VPN Gate public relays • Updated $lastUpdatedLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = VpnColors.TextSecondary
                        )
                    }
                }
                if (selectedTab == 0) {
                    FilledTonalIconButton(
                        onClick = onRefreshFreeServers,
                        enabled = !isLoadingFreeServers,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = VpnColors.TextPrimary
                        ),
                        modifier = Modifier.size(44.dp)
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

            Spacer(modifier = Modifier.height(12.dp))

            // Expressive Pill Segmented Switcher
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, VpnColors.SurfaceBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SegmentedTabButton(
                        title = "Free (${freeServers.size})",
                        icon = Icons.Default.Public,
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    SegmentedTabButton(
                        title = "WireGuard (${wireGuardProfiles.size})",
                        icon = Icons.Default.VpnKey,
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (selectedTab == 0) {
                FreeServersTabContent(
                    freeServers = freeServers,
                    filteredServers = filteredFreeServers,
                    countryCounts = countryCounts,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    selectedCountryCode = selectedCountryCode,
                    onSelectCountryCode = { selectedCountryCode = it },
                    sortMode = sortMode,
                    onSelectSortMode = { sortMode = it },
                    isLoading = isLoadingFreeServers,
                    errorMessage = freeServersError,
                    isSmartAutoSelected = selectedSource == SelectedServerSource.SMART_AUTO,
                    selectedFreeServerId = if (selectedSource == SelectedServerSource.FREE_SERVER) {
                        selectedFreeServerId
                    } else {
                        null
                    },
                    onSelectSmartAuto = onSelectSmartAuto,
                    onSelectServer = onSelectFreeServer,
                    onRefresh = onRefreshFreeServers
                )
            } else {
                WireGuardTabContent(
                    profiles = wireGuardProfiles,
                    selectedProfileName = if (selectedSource == SelectedServerSource.WIREGUARD) {
                        selectedWireGuardName
                    } else {
                        null
                    },
                    onSelectProfile = onSelectWireGuardProfile,
                    onImport = onImportWireGuard,
                    onPaste = onPasteWireGuard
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
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) VpnColors.AccentCyan else VpnColors.TextSecondary,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) VpnColors.TextPrimary else VpnColors.TextSecondary
            )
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
    onSearchQueryChange: (String) -> Unit,
    selectedCountryCode: String?,
    onSelectCountryCode: (String?) -> Unit,
    sortMode: FreeServerSort,
    onSelectSortMode: (FreeServerSort) -> Unit,
    isLoading: Boolean,
    errorMessage: String?,
    isSmartAutoSelected: Boolean,
    selectedFreeServerId: String?,
    onSelectSmartAuto: () -> Unit,
    onSelectServer: (FreeVpnServer) -> Unit,
    onRefresh: () -> Unit
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = VpnColors.SurfaceCard,
        labelColor = VpnColors.TextSecondary,
        selectedContainerColor = VpnColors.AccentBlue.copy(alpha = 0.22f),
        selectedLabelColor = VpnColors.TextPrimary
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            placeholder = {
                Text(
                    text = "Search country, host, or IP...",
                    color = VpnColors.TextMuted
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = VpnColors.TextSecondary
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = VpnColors.TextSecondary
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = VpnColors.SurfaceCard,
                unfocusedContainerColor = VpnColors.SurfaceCard,
                focusedBorderColor = VpnColors.AccentBlue,
                unfocusedBorderColor = VpnColors.SurfaceBorder,
                focusedTextColor = VpnColors.TextPrimary,
                unfocusedTextColor = VpnColors.TextPrimary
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
                        label = { Text("All (${freeServers.size})") },
                        colors = chipColors,
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selectedCountryCode == null,
                            borderColor = VpnColors.SurfaceBorder,
                            selectedBorderColor = VpnColors.AccentBlue
                        )
                    )
                }
                items(countryCounts, key = { it.first }) { (code, countryName, count) ->
                    val isSelected = selectedCountryCode == code
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onSelectCountryCode(if (isSelected) null else code)
                        },
                        label = { Text("${countryCodeToFlag(code)} $countryName ($count)") },
                        colors = chipColors,
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = VpnColors.SurfaceBorder,
                            selectedBorderColor = VpnColors.AccentBlue
                        )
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
                text = "Sort:",
                style = MaterialTheme.typography.labelMedium,
                color = VpnColors.TextMuted
            )
            FreeServerSort.entries.forEach { mode ->
                val isSelected = sortMode == mode
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectSortMode(mode) },
                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                    colors = chipColors,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = VpnColors.SurfaceBorder,
                        selectedBorderColor = VpnColors.AccentCyan
                    )
                )
            }
        }

        HorizontalDivider(color = VpnColors.SurfaceBorder.copy(alpha = 0.6f))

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
                            color = VpnColors.AccentCyan,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Fetching free servers...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VpnColors.TextSecondary
                        )
                    }
                }
            }

            freeServers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = errorMessage ?: "No free servers available right now.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VpnColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onRefresh,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            filteredServers.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No servers match your filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VpnColors.TextSecondary
                    )
                }
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (searchQuery.isBlank() && selectedCountryCode == null) {
                        item(key = "smart_auto_quick_pick") {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onSelectSmartAuto() },
                                shape = RoundedCornerShape(18.dp),
                                color = Color.Transparent,
                                border = BorderStroke(
                                    width = if (isSmartAutoSelected) 1.6.dp else 1.dp,
                                    brush = Brush.horizontalGradient(
                                        listOf(VpnColors.AccentBlue, VpnColors.AccentCyan)
                                    )
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    VpnColors.AccentBlue.copy(alpha = if (isSmartAutoSelected) 0.28f else 0.18f),
                                                    VpnColors.AccentCyan.copy(alpha = if (isSmartAutoSelected) 0.16f else 0.08f)
                                                )
                                            )
                                        )
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(VpnColors.AccentBlue.copy(alpha = 0.3f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Bolt,
                                            contentDescription = null,
                                            tint = VpnColors.AccentCyan
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Smart Auto (Fastest & Reliable)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = VpnColors.TextPrimary
                                        )
                                        Text(
                                            text = "Tests live ping & auto-switches if a relay is busy",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = VpnColors.TextSecondary
                                        )
                                    }
                                    if (isSmartAutoSelected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = VpnColors.AccentCyan,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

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

@Composable
private fun FreeServerRow(
    server: FreeVpnServer,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) VpnColors.AccentBlue else VpnColors.SurfaceBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(VpnColors.BackgroundDeep.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = server.flagEmoji,
                    fontSize = 22.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.countryLong,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = VpnColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ProtocolBadge(text = server.transportProtocol)
                    Text(
                        text = "${server.hostName} • ${server.sessions} online",
                        style = MaterialTheme.typography.bodySmall,
                        color = VpnColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.formattedPing,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = pingQualityColor(server.effectivePingMs)
                    )
                    SignalBars(pingMs = server.effectivePingMs)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = server.formattedSpeed,
                    style = MaterialTheme.typography.labelSmall,
                    color = VpnColors.TextMuted
                )
            }
            if (isSelected) {
                Spacer(modifier = Modifier.width(10.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = VpnColors.AccentCyan,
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
    onImport: () -> Unit,
    onPaste: () -> Unit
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
            OutlinedButton(
                onClick = onImport,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, VpnColors.SurfaceBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = VpnColors.TextPrimary)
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
                onClick = onPaste,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, VpnColors.SurfaceBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = VpnColors.TextPrimary)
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
                shape = RoundedCornerShape(18.dp),
                color = VpnColors.SurfaceCard,
                border = BorderStroke(1.dp, VpnColors.SurfaceBorder)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "No private WireGuard configs yet",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = VpnColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Import a .conf file or paste your private WireGuard config for maximum family privacy, or switch to the Free tab to connect right away.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VpnColors.TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(profiles, key = { it.name }) { profile ->
                    val isSelected = profile.name == selectedProfileName
                    Surface(
                        onClick = { onSelectProfile(profile) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) VpnColors.SurfaceElevated else VpnColors.SurfaceCard,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) VpnColors.AccentBlue else VpnColors.SurfaceBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(VpnColors.BackgroundDeep.copy(alpha = 0.65f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VpnKey,
                                    contentDescription = null,
                                    tint = VpnColors.AccentCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = VpnColors.TextPrimary
                                )
                                Text(
                                    text = if (profile.isBuiltIn) "Built-in WireGuard profile" else "Custom WireGuard config",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VpnColors.TextSecondary
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = VpnColors.AccentCyan
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
