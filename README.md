<div align="center">

```
██████╗ ██████╗  ██████╗ ██╗  ██╗██╗   ██╗██████╗ ██████╗  ██████╗ ██╗██████╗
██╔══██╗██╔══██╗██╔═══██╗╚██╗██╔╝╚██╗ ██╔╝██╔══██╗██╔══██╗██╔═══██╗██║██╔══██╗
██████╔╝██████╔╝██║   ██║ ╚███╔╝  ╚████╔╝ ██║  ██║██████╔╝██║   ██║██║██║  ██║
██╔═══╝ ██╔══██╗██║   ██║ ██╔██╗   ╚██╔╝  ██║  ██║██╔══██╗██║   ██║██║██║  ██║
██║     ██║  ██║╚██████╔╝██╔╝ ██╗   ██║   ██████╔╝██║  ██║╚██████╔╝██║██████╔╝
╚═╝     ╚═╝  ╚═╝ ╚═════╝ ╚═╝  ╚═╝   ╚═╝   ╚═════╝ ╚═╝  ╚═╝ ╚═════╝ ╚═╝╚═════╝
```

**Enterprise-grade MITM Proxy for Rooted & Kali Android**

*Intercept · Decrypt · Inspect · Detect*

---

[![Build APK](https://github.com/YOUR_USERNAME/ProxyDroid/actions/workflows/android.yml/badge.svg)](https://github.com/YOUR_USERNAME/ProxyDroid/actions/workflows/android.yml)
[![API Level](https://img.shields.io/badge/API-26%2B-brightgreen?style=flat-square)](https://developer.android.com/about/versions/oreo)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.10-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org)
[![Netty](https://img.shields.io/badge/Netty-4.1.100-FF6B35?style=flat-square)](https://netty.io)
[![BouncyCastle](https://img.shields.io/badge/BouncyCastle-1.70-4FC3F7?style=flat-square)](https://bouncycastle.org)
[![License](https://img.shields.io/badge/License-MIT-yellow?style=flat-square)](LICENSE)

<br/>

> ⚠️ **UNTUK KEGUNAAN AUTHORIZED SECURITY TESTING SAHAJA.**
> Hanya gunakan pada peranti dan rangkaian yang anda miliki atau mempunyai kebenaran bertulis untuk diuji.

</div>

---

## 📸 Screenshots

```
┌─────────────────────────────────────────┐
│  ProxyDroid              [Clear] [⋮]    │
├─────────────────────────────────────────┤
│  ● Running               [Enable ●]     │
│  Port: 8080                             │
│  Uptime: 00:42:17                       │
├──────────┬──────────┬──────────┬────────┤
│ REQUESTS │INTERCEPT │  SQLi    │TRANSFER│
│   1,247  │  1,246   │    3     │ 4.2MB  │
├─────────────────────────────────────────┤
│ ACTIVE CONNECTIONS                      │
│         12                              │
├─────────────────────────────────────────┤
│ TRAFFIC LOG                             │
│ ┌─────────────────────────────────────┐ │
│ │ POST  HTTPS  api.target.com   200   │ │
│ │ /v2/login?user=admin              │ │
│ │ 12:34:56.789     2.1KB    42ms    │ │
│ │ ⚠ SQLi [UNION SELECT] in: user=..│ │
│ ├─────────────────────────────────────┤ │
│ │ GET   HTTPS  cdn.target.com   200  │ │
│ │ /assets/main.js                   │ │
│ │ 12:34:55.210     84.3KB   18ms   │ │
│ └─────────────────────────────────────┘ │
└─────────────────────────────────────────┘
```

---

## 🔍 Apa itu ProxyDroid?

**ProxyDroid** ialah alat *explicit HTTP/HTTPS MITM proxy* yang dibina khas untuk Android berakar umbi (rooted) dan persekitaran Kali Linux Mobile. Ia membolehkan security researcher untuk memintas, menyahsulit, dan menganalisis trafik rangkaian secara masa nyata — serupa dengan Burp Suite atau mitmproxy, tetapi berjalan terus pada peranti Android anda.

### Kenapa ProxyDroid berbeza?

| Ciri | Burp Suite | mitmproxy | **ProxyDroid** |
|------|-----------|-----------|----------------|
| Berjalan pada Android | ❌ | ❌ | ✅ |
| SSL MITM dengan BouncyCastle | ✅ | ✅ | ✅ |
| Passive SQLi Scanner | ❌ | ❌ | ✅ |
| Material Dark Native UI | ❌ | ❌ | ✅ |
| Zero dependencies diluar APK | ❌ | ❌ | ✅ |
| Open Source | ❌ | ✅ | ✅ |

---

## ✨ Ciri-ciri Utama

### 🔐 SSL/TLS MITM Interception
- Jana sijil CA dinamik menggunakan **BouncyCastle PKI**
- Hasilkan sijil per-domain yang ditandatangani oleh CA tempatan
- Cache SSL context dengan LRU bounded (512 entri) — tiada rebuild sia-sia
- SSL handshake timeout: 15 saat (mencegah proxy stall dari client yang rosak)

### 🕵️ Passive SQLi Scanner
Analisis setiap request yang dipintas menggunakan **15 signature pattern** tanpa mengubah trafik:

| Pattern | Keterangan | Severity |
|---------|-----------|----------|
| `UNION SELECT` | Classic union-based injection | 🔴 CRITICAL |
| `SLEEP()` / `WAITFOR DELAY` | Time-based blind injection | 🔴 CRITICAL |
| `; DROP TABLE` | Stacked queries | 🔴 CRITICAL |
| `extractvalue()` | Error-based injection | 🔴 CRITICAL |
| `xp_cmdshell` | MSSQL command execution | 🔴 CRITICAL |
| `LOAD_FILE` / `INTO OUTFILE` | File system access | 🔴 CRITICAL |
| `OR 1=1` / `AND 1=1` | Boolean blind injection | 🟡 WARNING |
| SQL Comments `--` `/**/` | Comment-based bypass | 🟡 WARNING |
| `information_schema` | DB schema probing | 🟡 WARNING |
| Hex encoding `0x414141` | Encoding bypass | 🟡 WARNING |

> Scanner menyokong **double-URL decode detection** untuk mengesan percubaan bypass.

### ⚡ Netty-Powered Engine
- Non-blocking I/O dengan NIO event loop (1 boss + 4 worker + 4 upstream threads)
- Zero per-request thread allocation — group dikongsi sepanjang hayat proxy
- `ReferenceCountUtil` digunakan pada semua `ByteBuf` path — tiada native memory leak
- Graceful shutdown dengan 5-saat timeout

### 📊 Real-time Dashboard
- **StateFlow** singleton (`StateOrchestrator`) — semua UI updates bersifat reaktif
- 5 stat cards: Requests, Intercepted, SQLi Alerts, Data Transferred, Active Connections
- Traffic log hingga **1,000 entri** dengan auto-eviction
- Colour-coded HTTP methods (GET/POST/PUT/DELETE/etc.)
- Status code highlighting (2xx hijau / 3xx oren / 4xx merah / 5xx ungu)

### 🔧 Enterprise-grade Architecture
- `AtomicBoolean` guard mencegah double-stop race condition dalam service lifecycle
- `@Synchronized` pada semua `StateOrchestrator` mutations — tiada race condition
- WakeLock 12 jam untuk sesi pentest panjang
- Foreground Service dengan persistent notification + butang Stop

---

## 🏗️ Seni Bina Projek

```
ProxyDroid/
│
├── .github/
│   └── workflows/
│       └── android.yml              # CI/CD: Auto-build Debug + Release APK
│
├── app/src/main/
│   │
│   ├── java/com/proxydroid/
│   │   │
│   │   ├── MainActivity.kt          # Material3 Dark dashboard (StateFlow observer)
│   │   │
│   │   ├── proxy/
│   │   │   ├── ProxyEngine.kt       # Netty ServerBootstrap + 3 handler classes
│   │   │   │                        # ├── ProxyFrontendHandler (HTTP/CONNECT router)
│   │   │   │                        # ├── MitmHttpHandler (intercept + scan + forward)
│   │   │   │                        # └── UpstreamRelayHandler (response relay)
│   │   │   └── CertificateAuthority.kt  # BouncyCastle CA + LRU cert & SSLContext cache
│   │   │
│   │   ├── scanner/
│   │   │   └── SqliScanner.kt       # 15-signature passive SQLi detector (64KB limit)
│   │   │
│   │   ├── service/
│   │   │   └── ProxyForegroundService.kt  # LifecycleService + WakeLock + uptime ticker
│   │   │
│   │   ├── state/
│   │   │   └── StateOrchestrator.kt # MutableStateFlow singleton (thread-safe)
│   │   │
│   │   └── ui/
│   │       └── TrafficAdapter.kt    # ListAdapter + DiffUtil for traffic log
│   │
│   ├── res/
│   │   ├── layout/
│   │   │   ├── activity_main.xml    # CoordinatorLayout dark dashboard
│   │   │   └── item_traffic.xml     # Traffic entry card with SQLi alert row
│   │   └── values/
│   │       ├── colors.xml           # Dark palette (#0F0F14 bg, accent colours)
│   │       ├── strings.xml
│   │       └── themes.xml           # MaterialComponents DayNight.DarkActionBar
│   │
│   └── AndroidManifest.xml          # FOREGROUND_SERVICE_DATA_SYNC + permissions
│
├── app/build.gradle.kts             # Netty 4.1.100 + BouncyCastle 1.70 + Material3
├── proguard-rules.pro               # Keep Netty + BC + com.proxydroid.*
└── README.md
```

### Aliran Data

```
 Client Device                ProxyDroid                 Target Server
      │                            │                           │
      │──── HTTP Request ─────────►│                           │
      │                            │  1. Decode request        │
      │◄─── 407 / 200 Est. ────────│  2. SQLi passive scan     │
      │                            │  3. Forward upstream ────►│
      │                            │                           │──── TLS Handshake
      │                            │◄─── Raw response ─────────│
      │                            │  4. Log to StateFlow      │
      │◄─── Response ──────────────│  5. Relay to client       │
      │                            │                           │

 For HTTPS CONNECT:
      │──── CONNECT host:443 ─────►│
      │◄─── 200 Connection Est. ───│
      │──── TLS ClientHello ───────►│  (BouncyCastle spoofed cert)
      │◄─── TLS ServerHello ───────│
      │──── Encrypted HTTP ────────►│  (decrypted by MITM SSL)
      │                             │──── Re-encrypted ────────►│
```

---

## 🚀 Permulaan Pantas

### Keperluan Sistem

| Komponen | Keperluan |
|----------|-----------|
| Android | 8.0+ (API 26), **rooted** |
| Kali Linux | NetHunter / chroot environment |
| Java | JDK 17 (untuk compile) |
| RAM peranti | ≥ 3 GB disyorkan |

### 1. Clone & Build

```bash
# Clone repository
git clone https://github.com/YOUR_USERNAME/ProxyDroid.git
cd ProxyDroid

# Build Debug APK
./gradlew assembleDebug

# Install terus ke peranti (USB debugging aktif)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Atau muat turun APK terus dari tab **[Releases](https://github.com/YOUR_USERNAME/ProxyDroid/releases)** atau **[Actions](https://github.com/YOUR_USERNAME/ProxyDroid/actions)**.

---

### 2. Pasang Sijil CA

Pada kali pertama ProxyDroid dijalankan, sijil CA dijana secara automatik dan dieksport ke:

```
/sdcard/Android/data/com.proxydroid/files/proxydroid_ca.crt
```

**Kaedah A — Melalui Settings (GUI):**
```
Settings → Security → More security settings
→ Install from storage → Pilih proxydroid_ca.crt
→ Nama: "ProxyDroid CA" → OK
```

**Kaedah B — Via ADB (lebih pantas):**
```bash
# Salin cert ke lokasi mudah capaian
adb pull /sdcard/Android/data/com.proxydroid/files/proxydroid_ca.crt .

# Install sebagai user CA (tidak memerlukan root)
adb push proxydroid_ca.crt /sdcard/Download/
# Kemudian ikuti Kaedah A dari Settings
```

**Kaedah C — System-level trust (memerlukan root, untuk Android 7+ app pinning bypass):**
```bash
# Dapatkan hash cert
openssl x509 -inform DER -in proxydroid_ca.crt -out proxydroid_ca.pem
HASH=$(openssl x509 -inform PEM -subject_hash_old -in proxydroid_ca.pem | head -1)

# Push ke system trusted store
adb root
adb remount
adb push proxydroid_ca.pem /system/etc/security/cacerts/${HASH}.0
adb shell chmod 644 /system/etc/security/cacerts/${HASH}.0
adb reboot
```

> ℹ️ Untuk app dengan Network Security Config, lihat [Bahagian Lanjutan](#-android-7-network-security-config-bypass).

---

### 3. Konfigurasi Proxy pada Peranti Target

**Wi-Fi Proxy (cara paling mudah):**
```
Wi-Fi → Tahan nama network → Modify Network
→ Advanced Options → Proxy: Manual
  Proxy hostname : 127.0.0.1    (jika peranti sama)
                   192.168.x.x  (jika peranti berbeza dalam LAN)
  Proxy port     : 8080
→ Save
```

**ADB Global Proxy (memerlukan root):**
```bash
adb shell settings put global http_proxy 127.0.0.1:8080
# Untuk hapus:
# adb shell settings put global http_proxy :0
```

---

### 4. Mulakan Proxy

1. Buka ProxyDroid
2. Toggle **Enable** → masukkan port (default: 8080)
3. Tap **Start**
4. Dashboard menunjukkan **● Running** — trafik akan mula muncul dalam Traffic Log

---

## 🛡️ Transparent Proxying via iptables

Untuk memintas trafik **tanpa konfigurasi manual** pada setiap client, gunakan iptables pada gateway Kali Linux atau hotspot Android berakar umbi.

### Kali Linux sebagai Gateway

```bash
#!/bin/bash
# proxydroid-transparent.sh
# Jalankan sebagai root pada Kali Linux yang bertindak sebagai Wi-Fi gateway

PROXY_IP="192.168.1.100"   # IP peranti ProxyDroid
PROXY_PORT="8080"
INTERFACE="eth0"            # Interface ke internet (tukar mengikut keperluan)
HOTSPOT="wlan0"             # Interface hotspot

# Aktifkan IP forwarding
echo 1 > /proc/sys/net/ipv4/ip_forward

# Redirect HTTP ke ProxyDroid
iptables -t nat -A PREROUTING -i ${HOTSPOT} -p tcp --dport 80 \
  -j DNAT --to-destination ${PROXY_IP}:${PROXY_PORT}

# Redirect HTTPS ke ProxyDroid
iptables -t nat -A PREROUTING -i ${HOTSPOT} -p tcp --dport 443 \
  -j DNAT --to-destination ${PROXY_IP}:${PROXY_PORT}

# Allow forwarding
iptables -A FORWARD -j ACCEPT

# NAT untuk traffic keluar
iptables -t nat -A POSTROUTING -o ${INTERFACE} -j MASQUERADE

echo "[+] Transparent proxy aktif. Semua HTTP/HTTPS ditukar ke ${PROXY_IP}:${PROXY_PORT}"
echo "[+] Semak rules: iptables -t nat -L -n -v"
```

```bash
# Beri permission dan jalankan
chmod +x proxydroid-transparent.sh
sudo ./proxydroid-transparent.sh

# Semak status
sudo iptables -t nat -L -n -v

# Untuk flush/revert semua rules
sudo iptables -t nat -F
sudo iptables -F
echo 0 > /proc/sys/net/ipv4/ip_forward
```

### Android Hotspot Berakar Umbi (Tanpa Kali)

```bash
# Jalankan terus pada Android dengan root
su

# Redirect HTTP
iptables -t nat -A PREROUTING -p tcp --dport 80 \
  -j REDIRECT --to-port 8080

# Redirect HTTPS
iptables -t nat -A PREROUTING -p tcp --dport 443 \
  -j REDIRECT --to-port 8080

# Semak
iptables -t nat -L -n

# Revert
iptables -t nat -F
```

### Kali NetHunter (All-in-one)

```bash
# NetHunter mempunyai UI untuk transparent proxy
# Atau guna arahan NetHunter CLI:
nethunter proxy start --port 8080 --ssl-mitm --ca /sdcard/proxydroid_ca.pem
```

---

## 🔬 Lanjutan

### Android 7+ Network Security Config Bypass

Aplikasi moden menggunakan `network_security_config.xml` untuk menolak user CA. Untuk bypass:

**Kaedah 1 — Patch APK target (tanpa root diperlukan pada target):**
```bash
# Decompile APK target
apktool d target_app.apk -o target_decompiled

# Edit/tambah network_security_config.xml
cat > target_decompiled/res/xml/network_security_config.xml << 'EOF'
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config cleartextTrafficPermitted="true">
        <trust-anchors>
            <certificates src="system" />
            <certificates src="user" />
        </trust-anchors>
    </base-config>
</network-security-config>
EOF

# Tambah rujukan dalam AndroidManifest.xml (jika belum ada)
# android:networkSecurityConfig="@xml/network_security_config"

# Recompile dan sign semula
apktool b target_decompiled -o target_patched.apk
apksigner sign --ks debug.keystore target_patched.apk
adb install target_patched.apk
```

**Kaedah 2 — Frida SSL Unpinning (tanpa decompile):**
```bash
# Install Frida server pada peranti
adb push frida-server /data/local/tmp/
adb shell chmod +x /data/local/tmp/frida-server
adb shell su -c /data/local/tmp/frida-server &

# Jalankan SSL kill switch
frida -U -f com.target.app \
  --codeshare akabe4/frida-multiple-unpinning \
  --no-pause
```

**Kaedah 3 — Magisk TrustUserCerts Module (sistem-wide):**
```
Magisk Manager → Search: "MagiskTrustUserCerts" atau "AlwaysTrustUserCerts"
→ Install → Reboot
```

---

### Analisis Trafik Lanjutan

```bash
# Export traffic log dari peranti
adb shell run-as com.proxydroid cat /data/data/com.proxydroid/files/traffic.log \
  > proxydroid_capture.log

# Filter SQLi alerts sahaja
grep "⚠ SQLi" proxydroid_capture.log

# Paip terus ke Wireshark (memerlukan tcpdump pada peranti)
adb shell su -c "tcpdump -i any -w /sdcard/capture.pcap port 8080" &
adb pull /sdcard/capture.pcap
wireshark capture.pcap
```

---

## ⚙️ Konfigurasi

### Tukar Port Default

Port default boleh diubah semasa toggle Enable di dalam app. Untuk tukar default secara kekal, edit dalam `ProxyForegroundService.kt`:

```kotlin
private const val DEFAULT_PORT = 9090   // Tukar ke port pilihan anda
```

### Laraskan Had Scan SQLi

Had badan scan (default 64 KB) boleh diubah dalam `SqliScanner.kt`:

```kotlin
private const val SCAN_BODY_LIMIT = 128 * 1024   // 128 KB
```

### Laraskan Saiz Cache Sijil

Cache LRU cert (default 512 domain) dalam `CertificateAuthority.kt`:

```kotlin
private const val MAX_CERT_CACHE = 1024   // Untuk persekitaran dengan ramai domain
```

### Tambah Signature SQLi Kustom

Buka `SqliScanner.kt` dan tambah dalam senarai `signatures`:

```kotlin
Signature(
    name     = "Custom Pattern",
    pattern  = Regex("""(?i)\byour_pattern_here\b"""),
    severity = AlertSeverity.CRITICAL
),
```

---

## 🔄 CI/CD Pipeline

GitHub Actions secara automatik membina APK setiap kali push ke `main`, `master`, atau `develop`:

```
Push ke GitHub
     │
     ▼
┌─────────────────────────────┐
│  ubuntu-latest runner       │
│  ├── Set up JDK 17          │
│  ├── Cache Gradle           │
│  ├── Run Lint               │
│  ├── assembleDebug   ──────────► ProxyDroid-Debug-{sha}.apk
│  └── assembleRelease ──────────► ProxyDroid-Release-{sha}.apk
└─────────────────────────────┘
     │
     ▼ (jika tag v*)
┌─────────────────────────────┐
│  Create GitHub Release      │
│  Attach kedua-dua APK       │
│  Auto-generate release notes│
└─────────────────────────────┘
```

**Trigger release build:**
```bash
git tag v1.2.0
git push origin v1.2.0
# APK tersedia dalam GitHub Releases dalam ~3 minit
```

---

## 📦 Dependencies

```kotlin
// Netty — Async networking engine
"io.netty:netty-codec-http:4.1.100.Final"
"io.netty:netty-handler:4.1.100.Final"
"io.netty:netty-transport:4.1.100.Final"

// BouncyCastle — PKI dan TLS certificate generation
"org.bouncycastle:bcprov-jdk15on:1.70"
"org.bouncycastle:bcpkix-jdk15on:1.70"

// Kotlin Coroutines — Async service lifecycle
"org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3"

// Material Design 3 — Dark UI components
"com.google.android.material:material:1.10.0"

// AndroidX Lifecycle — LifecycleService + StateFlow integration
"androidx.lifecycle:lifecycle-service:2.6.2"
"androidx.lifecycle:lifecycle-viewmodel-ktx:2.6.2"
```

---

## 🐛 Sejarah Audit & Pembetulan Bug

Versi 2 melalui **15-item security & stability audit** oleh Senior QA Engineer:

| Keterukan | Bilangan | Status |
|-----------|---------|--------|
| 🔴 CRITICAL | 4 | ✅ Diperbaiki |
| 🟠 HIGH | 3 | ✅ Diperbaiki |
| 🟡 MEDIUM | 4 | ✅ Diperbaiki |
| 🔵 LOW | 4 | ✅ Diperbaiki |

**Bug kritikal yang diperbaiki:**
- `NioEventLoopGroup` dicipta per-request → **4 threads × N requests = OOM** selepas ~200 requests
- `pipeline.remove(this)` dalam lambda → `this` = ChannelFutureListener, bukan Handler → **crash**
- `pipeline.remove("httpRequestDecoder")` → Netty menamakan sebagai `"HttpRequestDecoder#0"` → **crash**
- Kaunter `activeConnections` tidak pernah dikurangkan → **kaunter hanya naik**

Lihat [AUDIT_REPORT.md](AUDIT_REPORT.md) untuk laporan penuh.

---

## ⚖️ Notis Undang-undang & Penggunaan Bertanggungjawab

ProxyDroid dibina untuk **authorized security testing** sahaja:

✅ **Penggunaan sah:**
- Menguji aplikasi anda sendiri
- Penetration testing dengan skop bertulis (NDA/SOW)
- Kajian keselamatan dalam persekitaran lab terkawal
- CTF (Capture The Flag) challenges
- Latihan keselamatan siber

❌ **Penggunaan tidak sah (boleh membawa pendakwaan):**
- Memintas trafik pihak ketiga tanpa kebenaran
- Menguji aplikasi atau sistem yang bukan milik anda
- Penggunaan dalam rangkaian awam tanpa kebenaran pengurusan

> Memintas trafik rangkaian tanpa kebenaran adalah **kesalahan jenayah** di bawah Akta Jenayah Komputer 1997 (Malaysia), Computer Fraud and Abuse Act (AS), Computer Misuse Act (UK), dan undang-undang serupa di kebanyakan bidang kuasa.

**Penulis dan penyumbang tidak menanggung sebarang liabiliti atas penggunaan yang tidak sah.**

---

## 🤝 Penyumbangan

Pull request dialu-alukan! Sila baca [CONTRIBUTING.md](CONTRIBUTING.md) terlebih dahulu.

```bash
# Fork → Clone → Branch
git checkout -b feature/tambah-scanner-xss

# Buat perubahan → Commit
git commit -m "feat: tambah passive XSS scanner"

# Push → Pull Request
git push origin feature/tambah-scanner-xss
```

**Area yang terbuka untuk sumbangan:**
- [ ] XSS signature scanner
- [ ] SSRF detection patterns
- [ ] Export log ke Burp Suite format (`.xml`)
- [ ] WebSocket MITM support
- [ ] Certificate pinning bypass automation
- [ ] Dark/Light theme toggle
- [ ] Filter & search dalam traffic log

---

## 📄 Lesen

```
MIT License

Copyright (c) 2025 ProxyDroid Contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.
```

---

<div align="center">

**Dibina dengan ❤️ untuk komuniti security research**

*ProxyDroid — Intercept. Inspect. Secure.*

</div>
