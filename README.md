# ProxyDroid 🔍

**Enterprise-grade explicit HTTP/HTTPS MITM proxy for rooted Android.**  
Built with Netty + BouncyCastle. Passive SQLi scanner. Material Dark UI. GitHub Actions CI/CD.

> ⚠️ **For authorized security testing only.** Only inspect traffic on devices and networks you own or have explicit written permission to test.

[![Build ProxyDroid APK](https://github.com/YOUR_USERNAME/ProxyDroid/actions/workflows/android.yml/badge.svg)](https://github.com/YOUR_USERNAME/ProxyDroid/actions/workflows/android.yml)
![Min SDK](https://img.shields.io/badge/minSdk-26-blue)
![Kotlin](https://img.shields.io/badge/kotlin-1.9.10-purple)

---

## Features

- **Explicit HTTP/HTTPS Proxy** — clients configure proxy settings manually (127.0.0.1:8080)
- **SSL/TLS MITM** — BouncyCastle generates per-domain certificates signed by a local CA
- **Passive SQLi Scanner** — 15 signature patterns, double-decode bypass detection
- **Real-time Dashboard** — Material3 Dark UI with live stat cards and traffic log
- **Foreground Service** — survives app backgrounding with WakeLock
- **GitHub Actions CI** — auto-builds Debug + Release APK on every push

---

## Architecture

```
ProxyDroid/
├── .github/workflows/android.yml       # CI/CD: auto-build APK
├── app/src/main/
│   ├── java/com/proxydroid/
│   │   ├── MainActivity.kt             # Material Dark dashboard
│   │   ├── proxy/
│   │   │   ├── CertificateAuthority.kt # BouncyCastle CA + per-domain cert gen
│   │   │   └── ProxyEngine.kt          # Netty server, MITM handlers, relay
│   │   ├── scanner/
│   │   │   └── SqliScanner.kt          # Passive signature-based SQLi detector
│   │   ├── service/
│   │   │   └── ProxyForegroundService.kt # Android Foreground Service
│   │   ├── state/
│   │   │   └── StateOrchestrator.kt    # MutableStateFlow singleton
│   │   └── ui/
│   │       └── TrafficAdapter.kt       # RecyclerView traffic log adapter
│   └── res/
│       ├── layout/activity_main.xml    # Dashboard layout
│       ├── layout/item_traffic.xml     # Traffic row layout
│       └── values/{colors,strings,themes}.xml
├── app/build.gradle.kts                # All dependencies
└── README.md
```

---

## Quick Start

### 1. Clone & Build

```bash
git clone https://github.com/YOUR_USERNAME/ProxyDroid.git
cd ProxyDroid
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

### 2. Install the CA Certificate

On first run, ProxyDroid generates a CA certificate at:
```
/sdcard/Android/data/com.proxydroid/files/proxydroid_ca.crt
```

Install it on **the device whose traffic you want to inspect**:
```
Settings → Security → More security settings → Install from storage → proxydroid_ca.crt
```

For Android 7+ apps with Network Security Config, add to the target app's `network_security_config.xml`:
```xml
<network-security-config>
    <base-config>
        <trust-anchors>
            <certificates src="user" />
            <certificates src="system" />
        </trust-anchors>
    </base-config>
</network-security-config>
```

### 3. Configure Device Proxy

On the device being tested, set HTTP proxy:
```
Wi-Fi → Modify Network → Advanced → Proxy: Manual
  Host: 127.0.0.1   (or ProxyDroid device IP for LAN testing)
  Port: 8080
```

### 4. Enable Proxy in App

Toggle the switch → enter port → tap **Start**.

---

## Transparent Proxying via iptables (Root/Kali Required)

For transparent interception without manually configuring each client, use iptables on a rooted device acting as a Wi-Fi hotspot or on a Kali Linux gateway.

### On Kali Linux (acting as gateway)

```bash
# Enable IP forwarding
echo 1 > /proc/sys/net/ipv4/ip_forward

# Redirect HTTP traffic to ProxyDroid
iptables -t nat -A PREROUTING -p tcp --dport 80 \
  -j REDIRECT --to-port 8080

# Redirect HTTPS traffic to ProxyDroid
iptables -t nat -A PREROUTING -p tcp --dport 443 \
  -j REDIRECT --to-port 8080

# Allow forwarding
iptables -A FORWARD -j ACCEPT
iptables -t nat -A POSTROUTING -j MASQUERADE

# Verify
iptables -t nat -L -n -v
```

### Restore (flush rules)

```bash
iptables -t nat -F
iptables -F
echo 0 > /proc/sys/net/ipv4/ip_forward
```

### On Rooted Android Device (acting as hotspot)

```bash
# Run as root (su)
su -c "iptables -t nat -A PREROUTING -p tcp --dport 80 -j REDIRECT --to-port 8080"
su -c "iptables -t nat -A PREROUTING -p tcp --dport 443 -j REDIRECT --to-port 8080"
```

---

## SQLi Detection Signatures

ProxyDroid's passive scanner decodes URL-encoded and double-encoded parameters before matching:

| Pattern | Severity | Example |
|---|---|---|
| UNION SELECT | CRITICAL | `' UNION SELECT 1,2,3--` |
| Boolean Blind | WARNING | `OR 1=1` / `AND 1=1` |
| Time-based | CRITICAL | `SLEEP(5)` / `WAITFOR DELAY` |
| Stacked Queries | CRITICAL | `; DROP TABLE users` |
| Error-based | CRITICAL | `extractvalue(1,...)` |
| SQL Comments | WARNING | `--` / `/**/` |
| LOAD_FILE / INTO OUTFILE | CRITICAL | File read/write |
| xp_cmdshell | CRITICAL | MSSQL command exec |
| Information Schema | WARNING | `information_schema.tables` |
| Hex Encoding | WARNING | `0x41414141` |

---

## Dependencies

| Library | Version | Purpose |
|---|---|---|
| Netty NIO | 4.1.100 | Async proxy server |
| BouncyCastle | 1.70 | TLS cert generation |
| Kotlin Coroutines | 1.7.3 | Async/Flow |
| Material3 | 1.10.0 | Dark UI components |
| OkHttp | 4.12.0 | Upstream HTTP client |

---

## GitHub Actions CI

Every push to `main`/`master`/`develop` triggers an automatic build:

- Runs lint checks
- Builds Debug APK
- Builds Release APK
- Uploads both as downloadable artifacts
- Creates a GitHub Release when you push a `v*` tag

```bash
# Trigger a release build
git tag v1.0.0
git push origin v1.0.0
```

---

## Legal Notice

This tool is intended for:
- Testing your own applications and APIs
- Authorized penetration testing engagements with written scope
- Security research in controlled lab environments

Intercepting third-party traffic without authorization violates computer crime laws in most jurisdictions. The author assumes no liability for misuse.
