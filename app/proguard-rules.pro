# Keep WireGuard JNI classes
-keep class com.wireguard.android.backend.** { *; }

# Keep OpenVPN 3 JNI classes and our SWIG director subclass
-keep class net.openvpn.ovpn3.** { *; }
-keep class com.family.vpn.FamilyOpenVpnService$** { *; }
