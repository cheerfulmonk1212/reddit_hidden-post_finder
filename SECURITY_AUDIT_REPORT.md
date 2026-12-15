# RedTrace — Security Audit & Verification Report

**Application**: RedTrace (`com.redtrace.app`) v1.0.0 (`versionCode = 1`)  
**Target Platform**: Android (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`)  
**Release Artifact**: [`dist/RedTrace-v1.0.0-release.apk`](dist/RedTrace-v1.0.0-release.apk) (`45,666,773` bytes / `43.55 MB`)  
**Artifact SHA-256**: `3c93ec4feecb766734db34c5ca6049e1b5cc4cca660d857bcf22c4957c774058` ([`.sha256`](dist/RedTrace-v1.0.0-release.apk.sha256))  
**Overall Gate Result**: **PASS — 0 Critical, 0 High, and 0 Medium unmitigated findings across Android Security Lint, `apksigner`, Trivy, Semgrep, and `mobsfscan`.**

---

## 1. Executive Summary of Automated Scans & Tests

| Gate / Tool | Scope | Report File | Result |
| --- | --- | --- | --- |
| **JVM Unit Tests** (`gradlew testDebugUnitTest`) | 18 suites (domain parsers, URI policy, OkHttp interceptors, repositories, Room mappers, OCR pipeline, exporters, all 4 Feature ViewModels) | Gradle test XML | **204 / 204 PASSED** (0 failures, 0 errors, 0 skipped) |
| **Android Security Lint** (`gradlew lintRelease`) | Full release APK + manifest + XML + Kotlin (`abortOnError = true`, 7 OWASP error rules) | [`security-reports/lint-results-release.xml`](security-reports/lint-results-release.xml) / [`.html`](security-reports/lint-results-release.html) | **PASS — 0 Fatal, 0 Errors, 0 Security findings** (22 benign non-security warnings: 17 dependency update notices, 1 AGP notice, 2 test `SdCardPath` literals, 1 `ModifierParameter`, 1 `ObsoleteSdkInt`) |
| **APK Signature Verification** (`apksigner verify --verbose --print-certs`) | `dist/RedTrace-v1.0.0-release.apk` (R8 Full Mode + resource shrinking) | [`security-reports/apksigner-verify.txt`](security-reports/apksigner-verify.txt) | **PASS — `Verifies`** (APK Signature Scheme **v2 = true**, **v3 = true**, RSA 2048-bit, 1 signer) |
| **Trivy Filesystem Scan** (`aquasec/trivy:latest`, Docker 29.9.3) | `vuln,secret,misconfig` across repository (excluding gitignored `local.properties`/`keystore`/build) | [`security-reports/trivy-report.json`](security-reports/trivy-report.json) | **PASS — 0 Vulnerabilities, 0 Secrets, 0 Misconfigurations** |
| **Semgrep SAST** (`semgrep/semgrep:latest`, `p/kotlin`, `p/secrets`, `p/owasp-top-ten`) | 80 rules across 94 files (Kotlin, XML, YAML, Gradle) | [`security-reports/semgrep-report.json`](security-reports/semgrep-report.json) | **PASS — 0 Errors, 0 Kotlin findings, 0 Secret findings, 0 CI findings** (1 expected `[WARNING] exported_activity` on `MainActivity` — required for `MAIN`/`LAUNCHER` + `ACTION_SEND`, mitigated as documented below) |
| **MobSF Static Analysis** (`opensecurity/mobsfscan:latest`, v1.2.0) | `redtrace-app/app/src/main` | [`security-reports/mobsfscan-report.json`](security-reports/mobsfscan-report.json) / [`.sarif`](security-reports/mobsfscan-report.sarif) | **PASS — 0 Kotlin code findings, 0 parse errors** (6 `INFO` defense-in-depth notes; 1 documented tool-limitation false positive `android_task_hijacking2` due to Kotlin DSL `targetSdk = 35` parsing — mitigated at both API 29+ and API 26–28 via `android:taskAffinity=""`) |

---

## 2. OWASP MASVS Security Controls Implemented

| MASVS Area | Control Implemented in RedTrace | Verification |
| --- | --- | --- |
| **MASVS-STORAGE** | `android:allowBackup="false"`, `android:fullBackupContent="false"`, `res/xml/data_extraction_rules.xml` explicitly excluding `root`, `file`, `database`, `sharedpref`, and `external` (with `path="."`) for both `<cloud-backup>` and `<device-transfer>`. Local cache obeys configurable TTL (default 24h) and supports 1-tap full wipe (`LocalVaultRepositoryImpl.wipeAllLocalData()` clearing Room tables, Coil caches, and `cacheDir/exports/`). | Verified via `lintRelease`, `mobsfscan`, and `LocalVaultRepositoryImplTest`. |
| **MASVS-NETWORK** | `res/xml/network_security_config.xml` sets `<base-config cleartextTrafficPermitted="false">` trusting system CAs only; `android:usesCleartextTraffic="false"` on `<application>`. All endpoints (`arctic-shift.photon-reddit.com`, `www.reddit.com`, `api.pullpush.io`) use HTTPS exclusively. `HttpLoggingInterceptor` is strictly `Level.NONE` in release builds (`!BuildConfig.DEBUG`). | Verified via `lintRelease`, `NetworkModule`, and `OkHttpInterceptorsTest`. |
| **MASVS-PLATFORM (IPC & Intents)** | All non-launcher components are explicitly `android:exported="false"` (including `androidx.core.content.FileProvider`, scoped strictly to `cache-path` `exports/` via `res/xml/file_paths.xml`). `MainActivity` sets `android:taskAffinity=""` (StrandHogg 2.0 defense for API 26–28 alongside `targetSdk = 35`). Incoming `ACTION_SEND` intents are validated by `IncomingIntentSanitizer` + `UriSecurityPolicy`: only external `content://` URIs are accepted for images (rejecting `file://`, `android.resource://`, ports/userinfo, single/double-encoded `..` traversal, `/data/data/`, `/data/user/`, `/proc/`, and `com.redtrace.app*` authorities); outgoing `ACTION_VIEW` links strictly allow `https://` allowlisted Reddit hosts only (rejecting `http://`, `javascript:`, `intent:`, `file:`, `data:`, `//`, and spoofed domains like `reddit.com.evil.com`). | Verified via `UriSecurityPolicyTest`, `IncomingIntentSanitizerTest`, `HomeViewModelTest`, `ProfileViewModelTest`, and Semgrep. |
| **MASVS-AUTH** | Optional Biometric / Device Credential App Lock (`BiometricAuthManager`, `androidx.biometric:biometric` with `BIOMETRIC_STRONG or DEVICE_CREDENTIAL`) enforced on `MainActivity` resume when enabled in Settings. | Verified via `SettingsViewModelTest` and static audit. |
| **MASVS-CODE & RESILIENCE** | 100% Kotlin application code (zero custom C/C++ JNI/NDK). R8 Full Mode (`isMinifyEnabled = true`, `isShrinkResources = true`, `android.enableR8.fullMode = true`) with explicit `proguard-rules.pro` rules stripping verbose/debug `android.util.Log` calls in release builds. Signing credentials are never hardcoded in tracked files (loaded from env vars or gitignored `local.properties`; keystore under gitignored `redtrace-app/keystore/`). APK signed with **Signature Scheme v2 & v3**. | Verified via `assembleRelease`, `apksigner verify`, and Trivy secret scan. |
| **Privacy & Scoped Storage** | 100% on-device offline ML Kit OCR (no screenshot upload). Scoped storage permissions: `READ_EXTERNAL_STORAGE` capped at `maxSdkVersion="32"`, `READ_MEDIA_IMAGES` (API 33+), `READ_MEDIA_VISUAL_USER_SELECTED` (API 34+) with automatic zero-permission Android System Photo Picker (`PickVisualMedia`) fallback on partial/denied access. Polite per-host token bucket + exponential backoff honoring `Retry-After` and `User-Agent: android:com.redtrace.app:v1.0.0`. | Verified via `AndroidManifest.xml`, `ScreenshotScannerRepositoryImplTest`, and `OkHttpInterceptorsTest`. |

---

## 3. Memory-Safety & Resource Lifecycle Controls

- **OOM-Proof Bitmap Decoding (`SafeBitmapLoader` + `BitmapSampleSizeCalculator`)**: Every gallery/shared `Uri` reads dimensions first (`inJustDecodeBounds = true`), computes a power-of-two `inSampleSize` capping the longest edge to `<= 1600px` (`<= 960px` for Tier 2 screening), applies EXIF orientation via `ExifInterface`, opens streams safely with `use {}`, and recycles intermediate rotated bitmaps immediately after ML Kit processing.
- **No Bitmaps or Activity/Context in ViewModels**: ViewModel state holds only immutable `String` URIs and domain models; Coil 3 is configured with a bounded `MemoryCache` (`maxSizePercent = 0.15`) and bounded disk cache (`32 MB`), sharing the hardened `OkHttpClient`.
- **Bounded Network & Heap**: `ResponseSizeLimitInterceptor` enforces a hard **10 MB** response body cap via both `Content-Length` pre-check and a streaming `ForwardingSource` byte counter (preventing OOM on chunked responses). OkHttp uses 15s timeouts and `ConnectionPool(5, 5, TimeUnit.MINUTES)`. Feed rendering uses Room-backed explicit cursor pagination (`pageSize = 50`) and `LazyColumn` with stable canonical fullname keys.
- **Lifecycle Hygiene**: `MlKitOcrEngine` implements `Closeable` and is closed in `HomeViewModel.onCleared()`; all Compose screens collect state via `collectAsStateWithLifecycle()`. Square LeakCanary (`2.14`) is wired as `debugImplementation`.

---

## 4. Real-Time Findings & Remediations Applied (Fix-and-Reverify Log)

Every defect caught by independent unit testing, static audit, and security scanners across Phases 1–4 was fixed at the root cause and re-verified without weakening any test or scanner gate:

1. **Android `<data-extraction-rules>` Schema Compliance (Phase 1 Static Audit)**: Added required `path="."` attribute to every `<exclude>` element in `redtrace-app/app/src/main/res/xml/data_extraction_rules.xml`. Verified via `lintRelease` (0 errors).
2. **`content://` Authority Port Hardening (Phase 1 Static Audit)**: Updated `UriSecurityPolicy.isSafeImageContentUri` to reject `uri.port != -1` and `:` in `rawAuthority`, and check both `rawAuthority` and `uri.host` against `appPackageName` (blocks `content://com.redtrace.app:80/...`). Verified via `UriSecurityPolicyTest`.
3. **Permalink Scheme Injection Defense (Phase 3 Unit Test Audit)**: `ProfileViewModelTest` caught that `UriSecurityPolicy.buildSafePermalinkUrl("javascript:alert(1)")` prepended `https://www.reddit.com/` to arbitrary non-`http(s)` inputs. Hardened `UriSecurityPolicy.buildSafePermalinkUrl` to reject all non-`https://` URI schemes (`^[A-Za-z][A-Za-z0-9+.-]*:`), protocol-relative `//` URLs, and non-Reddit relative roots; hardened `ProfileViewModel.openExternalUrl` to route only single-slash relative paths to `buildSafePermalinkUrl`. Verified 204/204 tests passing.
4. **StrandHogg 2.0 / Task Hijacking Mitigation (Phase 4 `mobsfscan`)**: Added `android:taskAffinity=""` to `<activity android:name=".MainActivity">` in `AndroidManifest.xml` to defend API 26–28 devices in addition to `targetSdk = 35`.
5. **Kotlin Parser Compatibility for `mobsfscan` (Phase 4 `mobsfscan`)**: Removed a trailing comma inside a function type parameter list in `ProfileViewModel.kt:53`, eliminating the `PartialParsing` warning (`0` parse errors across all 67 production Kotlin files).
6. **GitHub Actions Supply-Chain Hardening (Phase 4 Semgrep)**: Fixed all 5 CI findings in `.github/workflows/build-and-security-audit.yml` — eliminated both `curl | bash` / `curl | sudo sh` pipes (downloads official `android` binary directly and runs Trivy via pinned `aquasec/trivy:0.58.2` container) and pinned all 4 `uses:` actions (`actions/checkout`, `actions/setup-java`, `actions/upload-artifact`) to full 40-character commit SHAs. Re-scan confirmed **0 CI findings**.

### Documented Expected / False-Positive Scanner Notes
- **Semgrep `[WARNING] exported_activity` (`AndroidManifest.xml:26`)**: `MainActivity` is intentionally `android:exported="true"` because it is the launcher activity and handles `ACTION_SEND` (`text/plain`, `image/*`). All incoming intent payloads are untrusted and sanitized via `IncomingIntentSanitizer` + `UriSecurityPolicy` before any I/O or navigation, and `android:taskAffinity=""` + optional Biometric lock are enforced.
- **`mobsfscan` `android_task_hijacking2` (`AndroidManifest.xml:26`)**: `mobsfscan 1.2.0` inspects Groovy `build.gradle` for `targetSdkVersion` and does not parse Kotlin DSL `targetSdk = 35` in `app/build.gradle.kts`, causing it to assume `targetSdk = 26`. RedTrace compiles and targets **API 35** (immune to StrandHogg 2.0 at OS level since API 29) and explicitly sets `android:taskAffinity=""` on `MainActivity` for API 26–28 defense.
- **`mobsfscan` 6 `INFO` notes**: Optional hardening suggestions (`android_certificate_transparency`, `android_prevent_screenshot`, `android_root_detection`, `android_safetynet`, `android_ssl_pinning`, `android_tapjacking`) — informational only; certificate pinning is intentionally omitted for third-party public APIs (`arctic-shift.photon-reddit.com`, `reddit.com`, `api.pullpush.io`) whose TLS certificates rotate frequently, relying instead on Android system trust store + HTTPS-only `network_security_config.xml`.

---

## 5. `apksigner` Verification Output (Exact)

Saved in [`security-reports/apksigner-verify.txt`](security-reports/apksigner-verify.txt):
```text
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1
Signer #1 certificate DN: CN=RedTrace, OU=Android, O=RedTrace, L=Local, ST=Local, C=US
Signer #1 certificate SHA-256 digest: faecf99899522af74467990f1b44f4e7fa8ebbb51c6cb4c59a886f121ff18aab
Signer #1 key algorithm: RSA
Signer #1 key size (bits): 2048
```

---

## 6. Runtime / Emulator Verification Status & CI Parity

- **Host Environment Checks**:
  - `android info`: `sdk: <ANDROID_SDK_ROOT>`, `version: 1.1.17205650`
  - `android emulator list`: empty (0 AVDs configured on the build host)
  - `adb devices`: empty (0 physical devices connected)
- **Verification Strategy**: Because no physical Android device or pre-configured AVD was attached on the host, interactive emulator screenshots (`android run` / `android layout` / `android screen capture`) were not executed on this machine. All UI state machines, Unidirectional Data Flow transitions, intent handling, filtering, pagination, OCR confirmation sheet states, analytics calculations, and biometric/wipe guards were verified via **204/204 passing JVM unit tests** (`HomeViewModelTest`, `ProfileViewModelTest`, `AnalyticsViewModelTest`, `SettingsViewModelTest`, plus 14 domain & core suites).
- **Reproducible CI Pipeline**: [`.github/workflows/build-and-security-audit.yml`](.github/workflows/build-and-security-audit.yml) runs on `ubuntu-latest` with JDK 17 + Android SDK 35 and executes `./gradlew testDebugUnitTest lintRelease assembleRelease`, `apksigner verify`, `Trivy`, `Semgrep`, and `mobsfscan` automatically on every push and pull request, uploading the signed APK, SHA-256 checksum, and all security reports as workflow artifacts.
