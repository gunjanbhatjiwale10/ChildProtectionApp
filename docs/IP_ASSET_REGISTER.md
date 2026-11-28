<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.1 — Intellectual Property & Brand Asset Register (Rev 1.4).
-->
# FamilyGuard™ v3.1 — Intellectual Property Asset Register (Rev 1.4)

**Declared Owner & Rights Holder:** Gunjan Bhatjiwale  
**Standard Copyright Notice:** `Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.`  
**Trademark Claim:** `FamilyGuard™` (unregistered trademark — **never** use `®` or represent registration as granted until formally registered with a trademark office)  
**Last Updated:** 2026-11-27 (v3.1 Correction Release)

---

## 1. Proprietary Assets Owned by Gunjan Bhatjiwale

| Asset ID | Category | Asset Name / Path | Description | Protection & Marking Status |
|---|---|---|---|---|
| IP-001 | Wordmark / Brand | `FamilyGuard™` | Primary product name across Android unified APK, Optional Companion Web Console, documentation, and manifests | Unregistered `™` notice displayed in Role Selection, Parent/Child About dialogs, Web Console header/footer |
| IP-002 | Unified Android APK | `/android/app` (`com.familyguard.app`, v3.1.0, `versionCode = 7`) | Unified single-APK Parent Mode (100% independent of Web Console) + Child Mode with strict encrypted store & service isolation, Role Selection, and ECDSA one-time unlock verification | Source headers (`Copyright © 2026 Gunjan Bhatjiwale`), release keystore signed with `CN=Gunjan Bhatjiwale` |
| IP-003 | Core Security & Sync SDK | `/android/core-model` | Asymmetric ECDSA P-256 `AsymmetricPolicySigner`, `FGUNLOCK1:` one-time Child unlock tokens, 256-bit `FGCHILD31`/`FGCHILD30` pairing & `FGGUARD1` multi-guardian invites, `DurableOutboxQueue`, `ReconciliationEngine`, `NetworkRecoveryMonitor`, `CloudSyncClient`, `V31PlatformModels`, `DiagnosticScrubber`, `IpLegalNotice` | Source headers + core JVM unit test suites |
| IP-004 | Firestore Security Rules & Verification Harness | `/firestore.rules`, `/firebase-blueprint.json`, `/security_spec.md`, `/test/firebase-rules/*` | Zero-trust multi-tenant family isolation rules, fixed 100-slot pilot inventory gate, `guardianSecurity` PIN isolation, multi-guardian RBAC, irreversible `CLOSING` deletion lock, UID-only `platformAdmin` allowlist, and real Firebase Emulator test suite | Proprietary schema, rules, and emulator test suite |
| IP-005 | Optional Companion Web Console | `/src/App.tsx`, `/src/firebase.ts`, `/src/components/LiveCloudFamilyConsole.tsx`, `/src/components/SupportTriageConsole.tsx`, `/src/components/MobileApkDownloadsConsole.tsx` | Optional Companion Guardian Web Console, UID-allowlisted Support Triage & Pilot Inventory viewer, 256-bit `FGCHILD31` pairing generator, DPDP export/5-stage family erasure, unified APK download portal | Footer copyright + interactive About & Legal Notice modal |
| IP-006 | Release Signing Keystore | `/android/keystore/familyguard-release.jks` (gitignored, local-only) | Private RSA-2048 release signing key (`CN=Gunjan Bhatjiwale, OU=FamilyGuard, O=Gunjan Bhatjiwale`) | Strictly excluded from VCS via `.gitignore` |
| IP-007 | Governance & Technical Specs | `/docs/ADR_v3.0.md`, `/docs/ADR_v3.1.md`, `/docs/PILOT_OPERATIONS_v3.1.md`, `/docs/IP_ASSET_REGISTER.md`, `/docs/SBOM_DEPENDENCY_REGISTER.md` | Architecture decision records (v3.0 historical + v3.1 additive), pilot operations & manual diagnostic purge runbook, IP ownership register, and third-party SBOM | Copyright notice in header |

---

## 2. Clean-Room & Attribution Controls
1. **No Unlicensed Copying:** All original Kotlin, TypeScript, Firestore rules, and documentation authored for FamilyGuard™ v3.0 / v3.1 are original proprietary works of Gunjan Bhatjiwale.
2. **Permissive Third-Party Separation:** All open-source dependencies (Apache 2.0 / MIT / ISC) are tracked separately in `/docs/SBOM_DEPENDENCY_REGISTER.md` with proper attribution in both Android (`IpLegalNotice.THIRD_PARTY_ATTRIBUTIONS`) and Web (`About & Legal Notice` modal).
3. **Trademark Honesty Rule:** No UI screen, manifest, README, or artifact uses the registered trademark symbol `®` or claims granted trademark/patent registration.
4. **Secret Hygiene:** Private signing keystores (`android/keystore/*.jks`, `keystore.properties`) and environment secrets are excluded via `.gitignore` and never bundled into privacy exports or diagnostic reports.

