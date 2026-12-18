# Keep WireGuard JNI classes
-keep class com.wireguard.android.backend.** { *; }

# Keep OpenVPN 3 JNI classes and our SWIG director subclass
-keep class net.openvpn.ovpn3.** { *; }
-keep class com.family.vpn.FamilyOpenVpnService$** { *; }

# Keep Xray-core (libv2ray) Go JNI bindings and callbacks
-keep class go.** { *; }
-keep class libv2ray.** { *; }
