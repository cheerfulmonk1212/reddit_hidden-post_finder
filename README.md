# RedTrace

**RedTrace** is a native Kotlin Android application (Jetpack Compose, Material 3, Clean Architecture + MVVM, Hilt, Room, ML Kit Text Recognition) for retrieving, exploring, filtering, and analyzing the **publicly posted** Reddit submission and comment history of any username — including curated/hidden profile tabs — via direct username/URL entry, Android Share-Sheet intents, or **one-tap on-device Screenshot OCR**.

> **Ethical & Privacy Guardrails**
> - Queries **only public, unauthenticated endpoints** for publicly posted content (`Arctic Shift`, `Reddit Public JSON`, and `PullPush`). Never bypasses authentication, accesses private/quarantined communities, or scrapes private messages.
> - Performs **100% on-device, offline OCR** via Google ML Kit Text Recognition — user screenshots never leave the device.
> - Enforces polite per-host rate limiting (token bucket + exponential backoff honoring `Retry-After`) with `User-Agent: android:com.redtrace.app:v1.0.0`.
> - Hardened to **OWASP MASVS** standards (HTTPS-only network security config, backups/extraction disabled, strict `content://` and `https://` URI sanitization, R8 Full Mode, v2+v3 APK signing).

---

## Architecture

RedTrace follows **Clean Architecture + MVVM** with Unidirectional Data Flow (`Compose UI -> ViewModel (StateFlow) -> Domain Parsers / Repository Interfaces -> Core DataSources`), 100% Kotlin (zero custom C/C++ JNI/NDK code), and a pure-Kotlin `domain/` layer with zero `android.*` imports.

```mermaid
flowchart TD
    UI["Jetpack Compose UI (Material 3 / Edge-to-Edge)"]
    NAV["RedTraceNavHost (Type-Safe Routes)"]
    HOME["feature/home (HomeViewModel + ScreenshotConfirmationSheet)"]
    PROF["feature/profile (ProfileViewModel + Deep Filters + Context Sheet)"]
    ANAL["feature/analytics (AnalyticsViewModel + 24x7 Canvas Heatmap)"]
    SETT["feature/settings (SettingsViewModel + Biometric + Wipe)"]

    DOM["domain/ (Pure Kotlin: Models, Repository Interfaces, Parsers)"]
    NET["core/network/ (OkHttp + Retrofit: Arctic Shift, Reddit Live/Search, PullPush)"]
    DB["core/database/ (Room Cache/Bookmarks + DataStore Preferences)"]
    OCR["core/ocr/ (MediaStore Discovery + SafeBitmapLoader + ML Kit OCR)"]
    SEC["core/security/ (IncomingIntentSanitizer + BiometricAuthManager + FileProvider Exporter)"]

    UI --> NAV
    NAV --> HOME
    NAV --> PROF
    NAV --> ANAL
    NAV --> SETT

    HOME --> DOM
    PROF --> DOM
    ANAL --> DOM
    SETT --> DOM

    DOM --> NET
    DOM --> DB
    DOM --> OCR
    DOM --> SEC
```

### Package Layout (`redtrace-app/app/src/main/java/com/redtrace/app/`)

| Package | Responsibility |
| --- | --- |
| `domain/model/` | Immutable domain models (`RedditActivityItem`, `ProfileSummary`, `SourceHealth`, `UsernameCandidate`, `AnalyticsSummary`, `ActivityFilter`, `PaginationCursor`, `AppSettings`). |
| `domain/repository/` | Repository contracts (`RedditHistoryRepository`, `LocalVaultRepository`, `SettingsRepository`, `ScreenshotScannerRepository`). |
| `domain/parser/` | Pure-Kotlin logic: `UsernameNormalizer`, `OcrUsernameExtractor`, `RedditMarkerScorer`, `ActivityMerger` (canonical `t3_`/`t1_` dedupe + truthful live-vs-archive diffing), `AnalyticsCalculator`, `BitmapSampleSizeCalculator`, `UriSecurityPolicy`. |
| `core/network/` | OkHttp interceptors (`UserAgentInterceptor`, `RateLimitAndRetryInterceptor`, `ResponseSizeLimitInterceptor` 10 MB cap), Retrofit services & DTOs for Arctic Shift, Reddit Public, and PullPush, and `RedditHistoryRepositoryImpl` (`supervisorScope` fan-out + Room TTL cache + cursor pagination). |
| `core/database/` | `RedTraceDatabase` (Room + KSP), DAOs, entities, `LocalVaultRepositoryImpl` (bookmarks, recent searches, TTL pruning, 1-tap full wipe), and `SettingsRepositoryImpl` (DataStore Preferences). |
| `core/ocr/` | `MediaStoreScreenshotDiscovery`, `SafeBitmapLoader` (bounds-first power-of-two downsampling + EXIF orientation + bitmap recycling), `MlKitOcrEngine` (closeable), and `ScreenshotScannerRepositoryImpl` (3-tier auto-selection). |
| `core/security/` | `IncomingIntentSanitizer` (`content://` + `https://` Reddit allowlist), `BiometricAuthManager` (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL`), and `HistoryExporter` (JSON / CSV / Markdown via `FileProvider` in `cacheDir/exports/`). |
| `feature/home/` | Username/URL search, recent searches, bookmarked profiles, 1-tap Scan Screenshot trigger, and Screenshot Confirmation Bottom Sheet. |
| `feature/profile/` | Unified activity feed, per-source health pills, truthful visibility status badges (`Live & Visible`, `Hidden from Profile`, `Archived (Deleted/Removed)`, `Live Unverified`), deep filters, explicit cursor `Load More`, comment context reconstructor, and export sheet. |
| `feature/analytics/` | Ranked subreddit footprint (tap-to-filter jump), 24×7 Jetpack Compose `Canvas` posting cadence heatmap (UTC / local timezone toggle), and profile visibility summary card. |
| `feature/settings/` | Cache TTL configuration, OCR auto-lookup toggle, Biometric/Device Credential app lock toggle, AMOLED dark mode toggle, and 1-tap Wipe All Local Data. |

---

## Scoped-Storage Permissions & Screenshot Auto-Selection

RedTrace requests the **minimum OS-appropriate permission** only when the user taps **"Scan Screenshot"**:

| Android Version | Manifest / Runtime Permission | Behavior |
| --- | --- | --- |
| **Android 14+ (API 34+)** | `READ_MEDIA_IMAGES` + `READ_MEDIA_VISUAL_USER_SELECTED` | Full access runs automatic 3-tier discovery of the newest Reddit screenshot. If only partial access is granted (and no Reddit screenshot is in the granted subset) or access is denied, RedTrace seamlessly opens the zero-permission **Android System Photo Picker** (`PickVisualMedia`) with an inline explanation. |
| **Android 13 (API 33)** | `READ_MEDIA_IMAGES` | Full access enables 1-tap auto-detection; declining falls back cleanly to the System Photo Picker. |
| **Android 8–12 (API 26–32)** | `READ_EXTERNAL_STORAGE` (`android:maxSdkVersion="32"`) | Grants read-only MediaStore screenshot queries on legacy APIs without requesting broad storage permissions on Android 13+. |

**3-Tier Auto-Selection Pipeline**:
1. **Tier 1 (Instant Filename Match)**: Checks the 15 newest screenshots in `MediaStore` for OEM Reddit screenshot filenames (`reddit`, `frontpage`, `narwhal`, `relay`, `infinity`, `boost`).
2. **Tier 2 (Short-Circuit Downsampled OCR)**: Evaluates at most the 5 newest screenshots sequentially (downsampled to `<= 960px` + EXIF-corrected) using `RedditMarkerScorer`, short-circuiting on the first positive match.
3. **Tier 3 (Graceful Fallback)**: Pre-selects the #1 newest screenshot and prominently displays **"Choose Another Image"** (`PickVisualMedia`).

All extracted handles appear in the **Screenshot Confirmation Bottom Sheet** with an EXIF-corrected Coil thumbnail, ranked `u/username` chips (`AutoModerator` deprioritized), and an inline editable username field to correct OCR ambiguities (`I`/`l`, `0`/`O`) in one tap.

---

## Sideloading the Release APK

The signed, R8-minified release APK and its SHA-256 checksum are published under `dist/`:
- `dist/RedTrace-v1.0.0-release.apk`
- `dist/RedTrace-v1.0.0-release.apk.sha256`

### 1. Verify Checksum Before Installing

**Windows PowerShell:**
```powershell
Get-FileHash .\dist\RedTrace-v1.0.0-release.apk -Algorithm SHA256
Get-Content .\dist\RedTrace-v1.0.0-release.apk.sha256
```

**Linux / macOS:**
```bash
sha256sum -c dist/RedTrace-v1.0.0-release.apk.sha256
```

### 2. Install via `android` CLI (Recommended)
```bash
android install --apks=dist/RedTrace-v1.0.0-release.apk
```

### 3. Install via `adb`
```bash
adb install -r dist/RedTrace-v1.0.0-release.apk
```

### 4. Direct On-Device File-Manager Sideload
1. Copy `dist/RedTrace-v1.0.0-release.apk` to your Android device (Android 8.0 / API 26 or newer).
2. Open the APK from the Files app; if prompted, allow **Install unknown apps** for your file manager.
3. Confirm installation — the APK is signed with **APK Signature Scheme v2 and v3** for smooth Android 8–15+ Package Installer verification.

---

## Building, Testing & Auditing From Source

### Prerequisites
- **JDK 17** (Eclipse Temurin 17 LTS recommended; `JAVA_HOME` configured)
- **Android CLI** (`android`) + **Android SDK 35** (`platforms/android-35`, `build-tools/35.0.0`, `platform-tools`; `ANDROID_HOME` configured)

### Release Signing Configuration
Signing secrets are **never hardcoded** in tracked files. Provide them via environment variables or gitignored `redtrace-app/local.properties`:
```properties
KEYSTORE_PATH=keystore/redtrace-release.jks
KEYSTORE_PASSWORD=<your-keystore-password>
KEY_ALIAS=redtrace-release
KEY_PASSWORD=<your-key-password>
```

To generate a local release keystore:
```bash
keytool -genkeypair -v \
  -keystore redtrace-app/keystore/redtrace-release.jks \
  -storetype PKCS12 -keyalg RSA -keysize 2048 -validity 10000 \
  -alias redtrace-release \
  -dname "CN=RedTrace, OU=Android, O=RedTrace, L=Local, S=Local, C=US"
```

### Build, Unit Test & Lint Commands

**Windows PowerShell:**
```powershell
cd redtrace-app
.\gradlew.bat testDebugUnitTest --no-daemon
.\gradlew.bat lintRelease --no-daemon
.\gradlew.bat assembleDebug assembleRelease --no-daemon
```

**Linux / macOS:**
```bash
cd redtrace-app
./gradlew testDebugUnitTest --no-daemon
./gradlew lintRelease --no-daemon
./gradlew assembleDebug assembleRelease --no-daemon
```

### Verify Signed APK
```bash
apksigner verify --verbose --print-certs dist/RedTrace-v1.0.0-release.apk
```

### Automated Security Audit & CI
See [`SECURITY_AUDIT_REPORT.md`](SECURITY_AUDIT_REPORT.md) for the complete OWASP MASVS assessment, memory-safety checklist, and scanner outputs, and [`.github/workflows/build-and-security-audit.yml`](.github/workflows/build-and-security-audit.yml) for the reproducible Ubuntu CI workflow running `testDebugUnitTest`, `lintRelease`, `assembleRelease`, `apksigner verify`, `Trivy`, `Semgrep`, and `mobsfscan`.
