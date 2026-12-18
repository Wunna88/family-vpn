package com.family.vpn

import android.app.Application
import com.wireguard.android.backend.GoBackend

class FamilyVpnApp : Application() {
    val backend: GoBackend by lazy { GoBackend(this) }
    val vpnGateRepository: VpnGateRepository by lazy { VpnGateRepository(this) }
    val vlessRepository: VlessServerRepository by lazy { VlessServerRepository(this) }
    val vpnController: VpnTunnelController by lazy {
        VpnTunnelController(this, backend, vpnGateRepository, vlessRepository)
    }
}
