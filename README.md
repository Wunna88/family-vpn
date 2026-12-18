# FamilyVPN (v1.3.1)

A lightweight, ad-free, open-source Android VPN app built with **Google Native Material 3 Expressive** (Jetpack Compose + Material You Dynamic Color) for simple one-tap family use on phones and tablets.

## Download Android App (Universal APK — Phones & Tablets)
- **Direct Download (`v1.3.1`, 16 MB):** [Download FamilyVPN-v1.3.1.apk](https://github.com/Wunna88/family-vpn/raw/main/releases/FamilyVPN-v1.3.1.apk)

### Install Tips
1. Tap the download link above in **Chrome** (or receive the `.apk` via Viber / Telegram).
2. Tap the downloaded file directly from **Chrome → Downloads** (or your phone's file manager) → **Install**.
3. If **Google Play Protect** asks to confirm an app from outside the Play Store, tap **More details → Install anyway**.
4. *(Pixel / stock Android tip: If `Files by Google` shows "Canceling...", open the APK from **Chrome → Downloads** instead.)*

## Features
- **One-Tap Smart Auto**: Probes up to 24 servers in parallel directly from your network and picks the fastest reliable server, with automatic 4-server failover and background network-change reconnect.
- **Myanmar-Ready Resilience**: Includes an offline VPN Gate bootstrap server list and automatically refreshes live servers once connected.
- **Dual Protocol Support**:
  - Free public VPN Gate servers (OpenVPN 3 native engine)
  - Custom WireGuard `.conf` file import or clipboard paste
- **Google Native Material You UI**: Adapts automatically to Android Light/Dark mode and your wallpaper color palette, with flat Material 3 Expressive polygon-morphing controls.
- **Natural Burmese Interactive Walkthrough**: Step-by-step spotlight guide for first-time users with a `Don't show this again` checkbox.
- **Universal Phone & Tablet Support**: Supports Android 7.0–16 (`minSdk 24`, `targetSdk 35`) across all 4 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`).

## Building a Signed Release APK
Signing secrets (`familyvpn-release.jks` and `keystore.properties`) are intentionally excluded via `.gitignore` for security.

To build a release APK locally:
1. Place `familyvpn-release.jks` and `keystore.properties` in the project root.
2. Run `:app:assembleRelease` in Android Studio.
