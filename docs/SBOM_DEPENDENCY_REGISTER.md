<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Software Bill of Materials (SBOM) & Third-Party License Register.
-->
# FamilyGuard™ v3.1 — SBOM & Third-Party Dependency Register

**Owner:** Gunjan Bhatjiwale  
**Release:** FamilyGuard™ v3.1 Correction Release (`com.familyguard.app` v3.1.0, `versionCode = 7` / Optional Companion Web Console)  
**Compliance Policy:** Permissive OSI-approved open-source licenses only (Apache-2.0, MIT, BSD, ISC). Zero GPL/AGPL copyleft dependencies in proprietary distribution artifacts.

---

## 1. Android Unified APK (`:app` & `:core-model`) Dependencies

| Component | Coordinate | Version | License | Purpose |
|---|---|---|---|---|
| Kotlin Stdlib & Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.9.0 | Apache-2.0 | Structured concurrency & network recovery flows |
| AndroidX Core KTX | `androidx.core:core-ktx` | 1.13.1 | Apache-2.0 | Android framework KTX helpers |
| AndroidX Activity Compose | `androidx.activity:activity-compose` | 1.9.3 | Apache-2.0 | Compose Activity & permission launchers |
| Jetpack Compose BOM | `androidx.compose:compose-bom` | 2024.10.00 | Apache-2.0 | Material 3 UI, Foundation, Graphics |
| AndroidX Lifecycle | `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.7 | Apache-2.0 | Lifecycle-aware Compose state collection |
| AndroidX CameraX | `androidx.camera:camera-{camera2,lifecycle,view}` | 1.4.0 | Apache-2.0 | On-device QR code camera preview & scanning |
| ZXing Core | `com.google.zxing:core` | 3.5.3 | Apache-2.0 | QR code generation (`FGCHILD31`, `FGCHILD30`, `FGGUARD1`, `FGUNLOCK1`, `FG1`) & decoding |
| JUnit 4 (Test Only) | `junit:junit` | 4.13.2 | EPL-1.0 | JVM unit tests (excluded from release APK) |
| org.json (Test Only) | `org.json:json` | 20240303 | JSON License (Permissive) | JVM unit test JSON runtime (Android provides framework `org.json`) |

---

## 2. Optional Companion Web Console (`package.json`) Dependencies

| Component | Package | License | Purpose |
|---|---|---|---|
| React & ReactDOM | `react`, `react-dom` | MIT | Optional Companion Web Console UI runtime |
| Firebase JS SDK | `firebase` | Apache-2.0 | Guardian Authentication & Cloud Firestore real-time sync |
| Vite | `vite`, `@vitejs/plugin-react` | MIT | Web build & dev bundler |
| Tailwind CSS | `tailwindcss`, `@tailwindcss/vite` | MIT | Utility-first styling |
| Lucide React | `lucide-react` | ISC | UI iconography |
| qrcode.react | `qrcode.react` | ISC | SVG QR rendering for `FGCHILD31:` & `FGGUARD1:` |
| TypeScript | `typescript` | Apache-2.0 | Static type checking |

### 2.1 Verification & Rules Tooling (Dev/Test Only — Not Shipped in Production Bundles)

| Component | Package | License | Purpose |
|---|---|---|---|
| Vitest | `vitest` | MIT | Automated Firebase Emulator rules test runner |
| Firebase Rules Unit Testing | `@firebase/rules-unit-testing` | Apache-2.0 | Real Cloud Firestore Emulator security rules execution |
| Firebase CLI | `firebase-tools` | MIT | Local Firebase Emulator Suite runner |
| Firebase Security Rules ESLint | `@firebase/eslint-plugin-security-rules`, `eslint` | Apache-2.0 / MIT | Static linting of `/firestore.rules` |

---

## 3. Cryptographic Primitives Used (Standard Platform APIs Only)
- **Android KeyStore (`AndroidKeyStore`):** Hardware-backed AES-256-GCM storage master keys (`fg_v30_parent_master_key`, `fg_v30_child_master_key`) and non-exportable ECDSA P-256 signing keypair (`fg_v30_policy_ecdsa_p256`, `SHA256withECDSA`) used for both policy signing and `FGUNLOCK1:` one-time Child unlock tokens.
- **Web Crypto API (`crypto.subtle`):** `PBKDF2` (HMAC-SHA256, 120,000 iterations), `SHA-256`, `HMAC-SHA256`, and `crypto.getRandomValues` (256-bit pairing and guardian invitation secrets).
- **Local LAN Encryption:** AES-256-GCM authenticated encryption with per-message random 96-bit IV, AAD family binding, and sliding timestamp/nonce replay defense (`_familyguard._tcp.`, port `8765`).

