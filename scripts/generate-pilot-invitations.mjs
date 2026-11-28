#!/usr/bin/env node
/**
 * Copyright © 2026 Gunjan Bhatjiwale. All rights reserved.
 * FamilyGuard™ v3.1 — Offline 100-Slot Pilot Invitation Generator (FR-02, Phase 3).
 *
 * Generates strictly <= 100 cryptographically random FG31-XXXX-XXXX-XXXX pilot codes
 * offline and writes TWO separated artifacts to an external directory (outside git):
 *   1. pilot-invitations-firestore-seed.json  (HASH-ONLY documents for Firebase Console seeding)
 *   2. pilot-invitations-PRIVATE-distribution.csv (PLAINTEXT codes for operator encrypted vault)
 *
 * Byte-for-byte hash parity with src/firebase.ts and PilotInvitationClaimHelper.kt:
 *   normalized = code.trim().toUpperCase().replace(/[^A-Z0-9]/g, '')
 *   codeHash   = SHA-256("FG31_PILOT_INVITE:" + normalized)
 *   docId      = "inv_" + codeHash.slice(0, 24)
 *
 * Usage:
 *   node scripts/generate-pilot-invitations.mjs --out-dir /secure/offline/path --count 100 --cohort pilot-wave-1 --ttl-days 90
 */

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

const MAX_CUMULATIVE_SLOTS = 100;
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; // 32 unambiguous chars (5 bits/char)

function parseArgs(argv) {
  const opts = {
    outDir: '',
    count: MAX_CUMULATIVE_SLOTS,
    startSlot: 1,
    cohort: 'pilot-wave-1',
    ttlDays: 90,
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--out-dir' && argv[i + 1]) opts.outDir = argv[++i];
    else if (a === '--count' && argv[i + 1]) opts.count = Number(argv[++i]);
    else if (a === '--start-slot' && argv[i + 1]) opts.startSlot = Number(argv[++i]);
    else if (a === '--cohort' && argv[i + 1]) opts.cohort = String(argv[++i]).trim().slice(0, 40);
    else if (a === '--ttl-days' && argv[i + 1]) opts.ttlDays = Number(argv[++i]);
    else if (a === '--help' || a === '-h') {
      console.log(
        'Usage: node scripts/generate-pilot-invitations.mjs --out-dir <external-dir> [--count 100] [--start-slot 1] [--cohort pilot-wave-1] [--ttl-days 90]'
      );
      process.exit(0);
    }
  }
  return opts;
}

function generatePilotCode() {
  // 12 random chars from 32-char alphabet => 60 bits of cryptographic entropy
  const bytes = crypto.randomBytes(12);
  let raw = '';
  for (let i = 0; i < 12; i++) {
    raw += ALPHABET[bytes[i] & 31];
  }
  return `FG31-${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}`;
}

function normalizeInviteCode(rawCode) {
  return rawCode.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
}

function computeInviteHash(rawCode) {
  const normalized = normalizeInviteCode(rawCode);
  return crypto.createHash('sha256').update(`FG31_PILOT_INVITE:${normalized}`, 'utf8').digest('hex');
}

function deriveDocId(codeHash) {
  return `inv_${codeHash.slice(0, 24)}`;
}

function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (!opts.outDir) {
    console.error('ERROR: --out-dir <external-directory> is required so plaintext codes are never written into the repository.');
    process.exit(2);
  }
  const resolvedOut = path.resolve(opts.outDir);
  const repoRoot = path.resolve(process.cwd());
  if (resolvedOut === repoRoot || resolvedOut.startsWith(repoRoot + path.sep)) {
    console.error(`ERROR: Refusing to write plaintext pilot codes inside the repository (${resolvedOut}). Choose an external directory (e.g. /tmp/fg31-pilot-out or an encrypted volume).`);
    process.exit(2);
  }

  if (!Number.isInteger(opts.count) || opts.count < 1 || opts.count > MAX_CUMULATIVE_SLOTS) {
    console.error(`ERROR: --count must be an integer between 1 and ${MAX_CUMULATIVE_SLOTS}.`);
    process.exit(2);
  }
  if (!Number.isInteger(opts.startSlot) || opts.startSlot < 1 || opts.startSlot + opts.count - 1 > MAX_CUMULATIVE_SLOTS) {
    console.error(`ERROR: startSlot..endSlot must stay strictly within 1..${MAX_CUMULATIVE_SLOTS}.`);
    process.exit(2);
  }
  if (!Number.isInteger(opts.ttlDays) || opts.ttlDays < 1 || opts.ttlDays > 365) {
    console.error('ERROR: --ttl-days must be an integer between 1 and 365.');
    process.exit(2);
  }

  const now = new Date();
  const expiresAt = new Date(now.getTime() + opts.ttlDays * 24 * 60 * 60 * 1000);
  const nowIso = now.toISOString();
  const expiresAtIso = expiresAt.toISOString();

  const seenHashes = new Set();
  const firestoreDocuments = {};
  const csvRows = ['slotNumber,docId,plaintextCode,cohortLabel,expiresAtIso'];

  for (let i = 0; i < opts.count; i++) {
    const slotNumber = opts.startSlot + i;
    let plaintext = '';
    let codeHash = '';
    do {
      plaintext = generatePilotCode();
      codeHash = computeInviteHash(plaintext);
    } while (seenHashes.has(codeHash));
    seenHashes.add(codeHash);

    const docId = deriveDocId(codeHash);
    firestoreDocuments[docId] = {
      codeHash,
      claimProof: '',
      status: 'AVAILABLE',
      invitationVersion: 1,
      slotNumber,
      cohortLabel: opts.cohort || 'pilot-wave-1',
      claimedByUid: '',
      claimedFamilyId: '',
      expiresAt: expiresAtIso,
      createdAt: nowIso,
      updatedAt: nowIso,
    };

    csvRows.push(`${slotNumber},${docId},${plaintext},${opts.cohort || 'pilot-wave-1'},${expiresAtIso}`);
  }

  fs.mkdirSync(resolvedOut, { recursive: true, mode: 0o700 });
  const seedJsonPath = path.join(resolvedOut, 'pilot-invitations-firestore-seed.json');
  const privateCsvPath = path.join(resolvedOut, 'pilot-invitations-PRIVATE-distribution.csv');

  fs.writeFileSync(
    seedJsonPath,
    JSON.stringify(
      {
        firebaseProjectId: 'steam-tine-083d0',
        firestoreDatabaseId: 'ai-studio-parentalcontrolp-f972d27d-393b-4202-87ed-02bb6b8b2899',
        collection: 'pilotInvitations',
        maxCumulativeSlots: MAX_CUMULATIVE_SLOTS,
        generatedAtIso: nowIso,
        note: 'Hash-only Firestore documents (zero plaintext codes). Convert ISO timestamp strings to Firestore Timestamps when seeding in Firebase Console.',
        documents: firestoreDocuments,
      },
      null,
      2
    ),
    { mode: 0o600 }
  );
  fs.writeFileSync(privateCsvPath, `${csvRows.join('\n')}\n`, { mode: 0o600 });

  console.log(`PILOT_SLOTS_GENERATED=${opts.count}`);
  console.log(`HASH_ONLY_SEED_JSON=${seedJsonPath}`);
  console.log(`PRIVATE_PLAINTEXT_CSV=${privateCsvPath}`);
  console.log('SECURITY_REMINDER: Store the CSV strictly in an encrypted offline vault and never commit it to Git or upload plaintext codes to Firestore.');
}

main();
