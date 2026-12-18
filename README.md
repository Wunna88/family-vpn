# FamilyVPN (v1.4 — Myanmar Stealth Edition)

A lightweight, ad-free, open-source Android VPN app built with **Google Native Material 3 Expressive** (Jetpack Compose + Material You Dynamic Color) with built-in **VLESS + REALITY (Xray-core)** to bypass Myanmar ISP DPI blocking.

## Download Android App (Phones & Tablets)
- **Direct Download (`v1.4`, ~36 MB, ARM64 + ARMv7):** [Download FamilyVPN-v1.4.apk](https://github.com/Wunna88/family-vpn/raw/main/releases/FamilyVPN-v1.4.apk)

### Install Tips
1. Tap the download link above in **Chrome** (or open the `.apk` from Viber / Telegram).
2. Tap the file directly in **Chrome → Downloads** (or your phone's file manager) → **Install**.
3. If **Google Play Protect** prompts for an app outside the Play Store, tap **More details → Install anyway**.
4. *(Pixel / stock Android tip: If `Files by Google` shows "Canceling...", open the APK from **Chrome → Downloads** instead.)*

## Features
- **Myanmar DPI Bypass (VLESS + REALITY via Xray-core):** Wraps VPN traffic inside a real TLS 1.3 HTTPS handshake (`xtls-rprx-vision` + uTLS) with encrypted DoH DNS so ISP DPI cannot detect or hijack it.
- **One-Tap Smart Auto (Real Internet Verification):** Pre-filters servers via TCP, then tests each VLESS + REALITY relay live with Xray-core against `gstatic.com/generate_204` before connecting — plus 4-server automatic failover and a 45-second background health watchdog.
- **Auto-Updated Free Stealth Feeds + Offline Seed:** Fetches live VLESS + REALITY relays over Myanmar-accessible jsDelivr/GitHub CDN mirrors, backed by 80 offline seed nodes.
- **1-Tap Private `vless://` / Subscription Support:** Paste your own private Singapore/Japan VPS `vless://`, `trojan://`, or `https://` subscription link directly from the clipboard inside **Change → Stealth**.
- **Backup Protocols:** Also includes OpenVPN (VPN Gate) and private WireGuard `.conf` support.
- **Google Native Material You UI & Natural Burmese Walkthrough:** Adapts automatically to Android Light/Dark mode and wallpaper colors, with a step-by-step Burmese guide.

## Building From Source
1. Download `libv2ray.aar` (`2dust/AndroidLibXrayLite v26.12.11+`) into `app/libs/libv2ray.aar`.
2. *(Optional for signed release)* Place `familyvpn-release.jks` and `keystore.properties` in the project root.
3. Run `:app:assembleRelease` in Android Studio.
