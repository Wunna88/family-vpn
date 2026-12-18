# FamilyVPN (v1.1)

A lightweight, ad-free, open-source Android VPN app built with **Material 3 Expressive** (Jetpack Compose) for simple one-tap family use on phones and tablets.

## Features
- **One-Tap Smart Auto**: Automatically probes servers in parallel and picks the fastest reachable server, with automatic 4-server failover and background network-change reconnect.
- **Myanmar-Ready Resilience**: Includes an offline VPN Gate bootstrap server list and automatically refreshes live servers once connected.
- **Dual Protocol Support**:
  - Free public VPN Gate servers (OpenVPN 3 native engine)
  - Custom WireGuard `.conf` file import or clipboard paste
- **Natural Burmese Interactive Walkthrough**: Step-by-step spotlight guide for first-time users with a "Don't show again" option.
- **Phone & Tablet Ready**: Responsive Material 3 Expressive layout for compact phones and wide tablets.

## Building a Signed Release APK
Signing secrets (`familyvpn-release.jks` and `keystore.properties`) are intentionally excluded via `.gitignore` for security.

To build a release APK locally:
1. Place `familyvpn-release.jks` and `keystore.properties` in the project root.
2. Run:
   ```bash
   ./gradlew :app:assembleRelease
   ```
   (Or run **Build → Generate Signed App Bundle / APK** in Android Studio.)
