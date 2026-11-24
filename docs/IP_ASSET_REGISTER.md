<!--
  Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
  FamilyGuard™ v3.0 — Intellectual Property & Brand Asset Register (Rev 1.3).
-->
# FamilyGuard™ v3.0 — Intellectual Property Asset Register (Rev 1.3)

**Declared Owner & Rights Holder:** Gunjan Bhatjiwale  
**Standard Copyright Notice:** `Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.`  
**Trademark Claim:** `FamilyGuard™` (unregistered trademark — **never** use `®` or represent registration as granted until formally registered with a trademark office)  
**Last Updated:** 2026-11-24 (v3.0 P0 Release)

---

## 1. Proprietary Assets Owned by Gunjan Bhatjiwale

| Asset ID | Category | Asset Name / Path | Description | Protection & Marking Status |
|---|---|---|---|---|
| IP-001 | Wordmark / Brand | `FamilyGuard™` | Primary product name across Android unified APK, Web Console, documentation, and manifests | Unregistered `™` notice displayed in Role Selection, Parent/Child About dialogs, Web Console header/footer |
| IP-002 | Unified Android APK | `/android/app` (`com.familyguard.app`) | Unified single-APK Parent Mode + Child Mode with strict encrypted store & service isolation, Role Selection, and PIN-gated role switching | Source headers (`Copyright © 2026 Gunjan Bhatjiwale`), release keystore signed with `CN=Gunjan Bhatjiwale` |
| IP-003 | Core Security & Sync SDK | `/android/core-model` | Asymmetric ECDSA P-256 `AsymmetricPolicySigner`, 256-bit `FGCHILD30` pairing protocol, `DurableOutboxQueue`, `ReconciliationEngine`, `NetworkRecoveryMonitor`, `CloudSyncClient`, `IpLegalNotice` | Source headers + unit tests (`FamilyGuardV30P0Test.kt`) |
| IP-004 | Firestore Security Rules & Blueprint | `/firestore.rules`, `/firebase-blueprint.json`, `/security_spec.md` | Zero-trust multi-tenant family isolation rules, single-use `FGCHILD30` claim validation, Child device write-scoping, Guardian-only deletion | Proprietary schema & rules |
| IP-005 | Web Console Application | `/src/App.tsx`, `/src/firebase.ts`, `/src/components/LiveCloudFamilyConsole.tsx`, `/src/components/MobileApkDownloadsConsole.tsx` | Companion Guardian Web Console, 256-bit pairing generator, sync cursor monitor, DPDP privacy export/erasure, unified APK download portal | Footer copyright + interactive About & IP Protection modal |
| IP-006 | Release Signing Keystore | `/android/keystore/familyguard-release.jks` (gitignored, local-only) | Private RSA-2048 release signing key (`CN=Gunjan Bhatjiwale, OU=FamilyGuard, O=Gunjan Bhatjiwale`) | Strictly excluded from VCS via `.gitignore` |
| IP-007 | Governance & Technical Specs | `/docs/ADR_v3.0.md`, `/docs/IP_ASSET_REGISTER.md`, `/docs/SBOM_DEPENDENCY_REGISTER.md` | Architecture decisions, IP ownership register, and third-party license/SBOM register | Copyright notice in header |

---

## 2. Clean-Room & Attribution Controls
1. **No Unlicensed Copying:** All original Kotlin, TypeScript, Firestore rules, and documentation authored for FamilyGuard™ v3.0 are original proprietary works of Gunjan Bhatjiwale.
2. **Permissive Third-Party Separation:** All open-source dependencies (Apache 2.0 / MIT) are tracked separately in `/docs/SBOM_DEPENDENCY_REGISTER.md` with proper attribution in both Android (`IpLegalNotice.THIRD_PARTY_ATTRIBUTIONS`) and Web (`About & IP Protection Notices` modal).
3. **Trademark Honesty Rule:** No UI screen, manifest, README, or artifact uses the registered trademark symbol `®` or claims granted trademark/patent registration.
4. **Secret Hygiene:** Private signing keystores (`android/keystore/*.jks`, `keystore.properties`) and environment secrets are excluded via `.gitignore` and never bundled into privacy exports.
