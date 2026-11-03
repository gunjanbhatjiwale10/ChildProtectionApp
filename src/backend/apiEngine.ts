import {
  generateUuid,
  getRandomBytesHex,
  sha256Hex,
  hmacSha256Base64Url,
  toBase64Url,
  fromBase64Url
} from './cryptoUtils';

export interface ParentAccountRecord {
  id: string;
  familyId: string;
  email: string;
  passwordHash: string;
  fullName: string;
  role: string;
  createdAt: string;
}

export interface FamilyRecord {
  id: string;
  name: string;
  createdAt: string;
  members: string[]; // parent IDs
}

export interface ChildRecord {
  id: string;
  familyId: string;
  displayName: string;
  ageBand: 'UNDER_9' | '9_TO_12' | '13_TO_15' | '16_PLUS';
  avatarId: string;
  createdAt: string;
}

export interface AuditRecord {
  id: string;
  familyId: string;
  actorId: string;
  actorType: 'PARENT' | 'DEVICE' | 'SYSTEM';
  action: string;
  targetResource: string;
  outcome: 'SUCCESS' | 'REJECTED' | 'FAILURE';
  timestamp: string;
}

export interface ProblemDetails {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  invalidFields?: Record<string, string>;
}

export interface DeviceRecord {
  id: string;
  familyId: string;
  childId?: string;
  deviceName: string;
  hardwareModel: string;
  osVersion: string;
  sdkInt: number;
  agentVersion: string;
  provisioningMode: 'STANDARD_COMPANION' | 'DEVICE_OWNER' | 'PROFILE_OWNER';
  enrollmentStatus: 'ENROLLED' | 'REVOKED' | 'SETUP_INCOMPLETE';
  healthStatus: 'HEALTHY' | 'DEGRADED' | 'OFFLINE' | 'REVOKED';
  capabilityProfile: Record<string, any>;
  lastSeenAt: string;
  enrolledAt: string;
  secretHash: string;
}

export interface PairingSessionRecord {
  id: string;
  familyId: string;
  childId?: string;
  tokenHash: string;
  tokenPlain: string;
  createdById: string;
  expiresAt: string;
  usedAt?: string;
  claimedByDeviceId?: string;
}

export interface AppRule {
  packageName: string;
  appName: string;
  category: 'GAMES' | 'SOCIAL' | 'ENTERTAINMENT' | 'EDUCATION' | 'UTILITY';
  limitMinutes?: number;
  blocked: boolean;
  mandatory?: boolean;
}

export interface BedtimeSchedule {
  enabled: boolean;
  weekday: { start: string; end: string };
  weekend: { start: string; end: string };
}

export interface PolicyPayload {
  dailyTotalLimitMinutes: number;
  categoryLimits: {
    GAMES: number;
    SOCIAL: number;
    ENTERTAINMENT: number;
    EDUCATION: number;
  };
  appRules: AppRule[];
  bedtimeSchedule: BedtimeSchedule;
  instantLockActive: boolean;
  instantLockReason?: string;
}

export interface PolicyVersionRecord {
  id: string;
  familyId: string;
  childId: string;
  version: number;
  schemaVersion: string;
  policyPayload: PolicyPayload;
  checksumSha256: string;
  createdByParentId: string;
  createdAt: string;
}

export interface DevicePolicyStatusRecord {
  deviceId: string;
  appliedVersion: number;
  enforcementState: 'ENFORCED' | 'ACKNOWLEDGED' | 'DEGRADED' | 'UNSUPPORTED';
  lastSyncedAt: string;
  degradedReason?: string;
}

export interface ExtraTimeRequestRecord {
  id: string;
  familyId: string;
  childId: string;
  deviceId: string;
  packageName: string;
  appName: string;
  requestedMinutes: number;
  reason?: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';
  requestedAt: string;
  expiresAt: string; // 15-minute TTL (900 seconds)
  decidedAt?: string;
  decidedByParentId?: string;
  decisionNote?: string;
}

export interface ExtraTimeGrantRecord {
  id: string;
  familyId: string;
  childId: string;
  deviceId: string;
  requestId?: string;
  packageName?: string;
  appName?: string;
  minutesGranted: number;
  grantedByParentId: string;
  grantedAt: string;
  expiresAt: string;
  grantSignature: string;
  isBonusTime: boolean;
}

// In-Memory Multi-Tenant Store simulating PostgreSQL 16 state
class FamilyGuardDatabase {
  public families = new Map<string, FamilyRecord>();
  public parents = new Map<string, ParentAccountRecord>();
  public parentsByEmail = new Map<string, string>(); // email -> parentId
  public children = new Map<string, ChildRecord[]>(); // familyId -> children
  public devices = new Map<string, DeviceRecord>();
  public pairingSessions = new Map<string, PairingSessionRecord>();
  public pairingByTokenHash = new Map<string, string>(); // tokenHash -> sessionId
  public policyVersions = new Map<string, PolicyVersionRecord[]>(); // childId -> versions array
  public devicePolicyStatus = new Map<string, DevicePolicyStatusRecord>(); // deviceId -> status
  public extraTimeRequests = new Map<string, ExtraTimeRequestRecord>(); // requestId -> request
  public extraTimeGrants = new Map<string, ExtraTimeGrantRecord[]>(); // deviceId -> array of grants
  public auditRecords: AuditRecord[] = [];

  public clear() {
    this.families.clear();
    this.parents.clear();
    this.parentsByEmail.clear();
    this.children.clear();
    this.devices.clear();
    this.pairingSessions.clear();
    this.pairingByTokenHash.clear();
    this.policyVersions.clear();
    this.devicePolicyStatus.clear();
    this.extraTimeRequests.clear();
    this.extraTimeGrants.clear();
    this.auditRecords = [];
  }
}

export const db = new FamilyGuardDatabase();

const JWT_SECRET = 'familyguard-production-jwt-secret-key-32-chars-min!';

// Cryptographic JWT Implementation (HMAC SHA-256)
export function signJwt(payload: Record<string, any>, expiresInSeconds = 900): string {
  const header = { alg: 'HS256', typ: 'JWT' };
  const exp = Math.floor(Date.now() / 1000) + expiresInSeconds;
  const fullPayload = { ...payload, exp, iat: Math.floor(Date.now() / 1000) };

  const encodedHeader = toBase64Url(JSON.stringify(header));
  const encodedPayload = toBase64Url(JSON.stringify(fullPayload));
  const signature = hmacSha256Base64Url(JWT_SECRET, `${encodedHeader}.${encodedPayload}`);

  return `${encodedHeader}.${encodedPayload}.${signature}`;
}

export function verifyJwt(token: string): { valid: boolean; claims?: any; error?: string } {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return { valid: false, error: 'Malformed token' };

    const [header, payload, sig] = parts;
    const expectedSig = hmacSha256Base64Url(JWT_SECRET, `${header}.${payload}`);

    if (sig !== expectedSig) return { valid: false, error: 'Invalid signature' };

    const claims = JSON.parse(fromBase64Url(payload));
    if (claims.exp && claims.exp < Math.floor(Date.now() / 1000)) {
      return { valid: false, error: 'Token expired' };
    }

    return { valid: true, claims };
  } catch (err: any) {
    return { valid: false, error: err.message };
  }
}

export function hashPassword(password: string): string {
  return sha256Hex(`salt-${password}`);
}

// REST API Service Methods implementing contracts from openapi.yaml
export const ApiEngine = {
  register(body: {
    email?: string;
    password?: string;
    fullName?: string;
    acceptTermsAndPrivacy?: boolean;
    familyName?: string;
  }): { status: number; body: any } {
    const errors: Record<string, string> = {};
    if (!body.email || !body.email.includes('@')) errors.email = 'Valid email is required';
    if (!body.password || body.password.length < 8) errors.password = 'Password must be at least 8 characters';
    if (!body.fullName || body.fullName.trim() === '') errors.fullName = 'Full name is required';
    if (!body.acceptTermsAndPrivacy) errors.acceptTermsAndPrivacy = 'Explicit consent is mandatory under DPDP Act';

    if (Object.keys(errors).length > 0) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Validation Error',
          status: 400,
          detail: 'One or more required fields failed validation',
          instance: '/v1/auth/register',
          invalidFields: errors
        } as ProblemDetails
      };
    }

    if (db.parentsByEmail.has(body.email!.toLowerCase())) {
      return {
        status: 409,
        body: {
          type: 'https://api.familyguard.internal/errors/DUPLICATE_ACCOUNT',
          title: 'Account Already Exists',
          status: 409,
          detail: `An account with email ${body.email} is already registered`,
          instance: '/v1/auth/register'
        } as ProblemDetails
      };
    }

    const familyId = generateUuid();
    const parentId = generateUuid();

    const family: FamilyRecord = {
      id: familyId,
      name: body.familyName || `${body.fullName}'s Family`,
      createdAt: new Date().toISOString(),
      members: [parentId]
    };

    const parent: ParentAccountRecord = {
      id: parentId,
      familyId,
      email: body.email!.toLowerCase(),
      passwordHash: hashPassword(body.password!),
      fullName: body.fullName!,
      role: 'PRIMARY_GUARDIAN',
      createdAt: new Date().toISOString()
    };

    db.families.set(familyId, family);
    db.parents.set(parentId, parent);
    db.parentsByEmail.set(parent.email, parentId);
    db.children.set(familyId, []);

    // Audit Record
    db.auditRecords.push({
      id: generateUuid(),
      familyId,
      actorId: parentId,
      actorType: 'PARENT',
      action: 'GUARDIAN_REGISTERED',
      targetResource: `family:${familyId}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    const accessToken = signJwt({ sub: parentId, family_id: familyId, role: 'PRIMARY_GUARDIAN', email: parent.email }, 900);
    const refreshToken = signJwt({ sub: parentId, family_id: familyId, type: 'REFRESH' }, 86400 * 30);

    return {
      status: 201,
      body: {
        accessToken,
        refreshToken,
        tokenType: 'Bearer',
        expiresInSeconds: 900,
        parent: {
          id: parentId,
          familyId,
          email: parent.email,
          fullName: parent.fullName,
          role: parent.role
        }
      }
    };
  },

  login(body: { email?: string; password?: string }): { status: number; body: any } {
    if (!body.email || !body.password) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Missing Credentials',
          status: 400,
          detail: 'Email and password are required',
          instance: '/v1/auth/login'
        }
      };
    }

    const parentId = db.parentsByEmail.get(body.email.toLowerCase());
    if (!parentId) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_CREDENTIALS',
          title: 'Unauthorized',
          status: 401,
          detail: 'Invalid email or password',
          instance: '/v1/auth/login'
        }
      };
    }

    const parent = db.parents.get(parentId)!;
    if (parent.passwordHash !== hashPassword(body.password)) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_CREDENTIALS',
          title: 'Unauthorized',
          status: 401,
          detail: 'Invalid email or password',
          instance: '/v1/auth/login'
        }
      };
    }

    const accessToken = signJwt({ sub: parent.id, family_id: parent.familyId, role: parent.role, email: parent.email }, 900);
    const refreshToken = signJwt({ sub: parent.id, family_id: parent.familyId, type: 'REFRESH' }, 86400 * 30);

    return {
      status: 200,
      body: {
        accessToken,
        refreshToken,
        tokenType: 'Bearer',
        expiresInSeconds: 900,
        parent: {
          id: parent.id,
          familyId: parent.familyId,
          email: parent.email,
          fullName: parent.fullName,
          role: parent.role
        }
      }
    };
  },

  getFamily(familyId: string, authHeader?: string): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: tokenResult.error || 'Token validation failed',
          instance: `/v1/families/${familyId}`
        }
      };
    }

    // STRICT TENANT BOUNDARY CHECK (STRIDE: BOLA / Cross-Tenant Access Prevention)
    if (tokenResult.claims.family_id !== familyId) {
      db.auditRecords.push({
        id: generateUuid(),
        familyId: tokenResult.claims.family_id,
        actorId: tokenResult.claims.sub,
        actorType: 'PARENT',
        action: 'CROSS_TENANT_ACCESS_ATTEMPT',
        targetResource: `family:${familyId}`,
        outcome: 'REJECTED',
        timestamp: new Date().toISOString()
      });

      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: `Authenticated guardian does not have access to family ID: ${familyId}`,
          instance: `/v1/families/${familyId}`
        }
      };
    }

    const family = db.families.get(familyId);
    if (!family) {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/NOT_FOUND',
          title: 'Family Not Found',
          status: 404,
          detail: `Family ${familyId} does not exist`,
          instance: `/v1/families/${familyId}`
        }
      };
    }

    const children = db.children.get(familyId) || [];

    return {
      status: 200,
      body: {
        id: family.id,
        name: family.name,
        createdAt: family.createdAt,
        children: children.map((c) => ({
          id: c.id,
          displayName: c.displayName,
          ageBand: c.ageBand,
          avatarId: c.avatarId,
          createdAt: c.createdAt,
          enrolledDevicesCount: 0
        }))
      }
    };
  },

  addChild(
    familyId: string,
    body: { displayName?: string; ageBand?: string; avatarId?: string },
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}/children`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: tokenResult.error || 'Token validation failed',
          instance: `/v1/families/${familyId}/children`
        }
      };
    }

    if (tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: `Authenticated guardian does not have access to family ID: ${familyId}`,
          instance: `/v1/families/${familyId}/children`
        }
      };
    }

    if (!body.displayName || body.displayName.trim() === '') {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Validation Failed',
          status: 400,
          detail: 'Child display name is required',
          instance: `/v1/families/${familyId}/children`
        }
      };
    }

    const validAgeBands = ['UNDER_9', '9_TO_12', '13_TO_15', '16_PLUS'];
    if (!body.ageBand || !validAgeBands.includes(body.ageBand)) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Validation Failed',
          status: 400,
          detail: 'Valid age band is required (UNDER_9, 9_TO_12, 13_TO_15, 16_PLUS)',
          instance: `/v1/families/${familyId}/children`
        }
      };
    }

    const child: ChildRecord = {
      id: generateUuid(),
      familyId,
      displayName: body.displayName.trim(),
      ageBand: body.ageBand as any,
      avatarId: body.avatarId || 'avatar_default',
      createdAt: new Date().toISOString()
    };

    const familyChildren = db.children.get(familyId) || [];
    familyChildren.push(child);
    db.children.set(familyId, familyChildren);

    db.auditRecords.push({
      id: generateUuid(),
      familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: 'CHILD_PROFILE_CREATED',
      targetResource: `child:${child.id}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 201,
      body: child
    };
  },

  createPairingSession(
    familyId: string,
    childId?: string,
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}/pairing-sessions`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid || tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: `Cannot generate pairing token for unauthorized family ${familyId}`,
          instance: `/v1/families/${familyId}/pairing-sessions`
        }
      };
    }

    const plainToken = String(Math.floor(100000 + Math.random() * 900000));
    const tokenHash = sha256Hex(plainToken);
    const sessionId = generateUuid();
    const expiresAt = new Date(Date.now() + 15 * 60 * 1000).toISOString();

    const session: PairingSessionRecord = {
      id: sessionId,
      familyId,
      childId,
      tokenHash,
      tokenPlain: plainToken,
      createdById: tokenResult.claims.sub,
      expiresAt
    };

    db.pairingSessions.set(sessionId, session);
    db.pairingByTokenHash.set(tokenHash, sessionId);

    db.auditRecords.push({
      id: generateUuid(),
      familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: 'PAIRING_SESSION_CREATED',
      targetResource: `pairing:${sessionId}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    const qrPayload = JSON.stringify({
      v: 1,
      sid: sessionId,
      fid: familyId,
      tok: plainToken,
      exp: Math.floor(Date.now() / 1000) + 900
    });

    return {
      status: 201,
      body: {
        sessionId,
        token: plainToken,
        qrPayload,
        expiresInSeconds: 900,
        expiresAt
      }
    };
  },

  claimDeviceEnrollment(body: {
    token?: string;
    deviceName?: string;
    hardwareModel?: string;
    osVersion?: string;
    sdkInt?: number;
    agentVersion?: string;
    isDeviceOwner?: boolean;
    hasUsageStats?: boolean;
    hasNotificationListener?: boolean;
    hasAccessibility?: boolean;
    hasOverlayPermission?: boolean;
    capabilityProfile?: any;
  }): { status: number; body: any } {
    if (!body.token || body.token.trim() === '') {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Token Required',
          status: 400,
          detail: 'Pairing token is required',
          instance: '/v1/device-enrollments/claim'
        }
      };
    }

    const inputHash = sha256Hex(body.token.trim());
    const sessionId = db.pairingByTokenHash.get(inputHash);

    if (!sessionId || !db.pairingSessions.has(sessionId)) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_PAIRING_TOKEN',
          title: 'Invalid Pairing Token',
          status: 400,
          detail: 'Pairing code is invalid or unrecognized',
          instance: '/v1/device-enrollments/claim'
        }
      };
    }

    const session = db.pairingSessions.get(sessionId)!;

    if (session.usedAt) {
      return {
        status: 410,
        body: {
          type: 'https://api.familyguard.internal/errors/TOKEN_ALREADY_USED',
          title: 'Pairing Token Already Claimed',
          status: 410,
          detail: 'Pairing token has already been claimed (Single-Use Violation)',
          instance: '/v1/device-enrollments/claim'
        }
      };
    }

    if (new Date(session.expiresAt).getTime() < Date.now()) {
      return {
        status: 410,
        body: {
          type: 'https://api.familyguard.internal/errors/TOKEN_EXPIRED',
          title: 'Pairing Token Expired',
          status: 410,
          detail: 'Pairing token has expired. Please generate a new code from parent app.',
          instance: '/v1/device-enrollments/claim'
        }
      };
    }

    const deviceId = generateUuid();
    const deviceSecret = getRandomBytesHex(32);
    const secretHash = sha256Hex(deviceSecret);

    session.usedAt = new Date().toISOString();
    session.claimedByDeviceId = deviceId;

    const profile = {
      isDeviceOwner: body.isDeviceOwner ?? false,
      hasUsageStats: body.hasUsageStats ?? true,
      hasNotificationListener: body.hasNotificationListener ?? true,
      hasAccessibility: body.hasAccessibility ?? false,
      hasOverlayPermission: body.hasOverlayPermission ?? true,
      androidVersion: body.osVersion || 'Android 14',
      sdkInt: body.sdkInt || 34,
      agentVersion: body.agentVersion || '1.0.0',
      ...(body.capabilityProfile || {})
    };
    const verifiedMode = profile.isDeviceOwner ? 'DEVICE_OWNER' : 'STANDARD_COMPANION';

    const deviceRecord: DeviceRecord = {
      id: deviceId,
      familyId: session.familyId,
      childId: session.childId,
      deviceName: body.deviceName || 'Android Child Device',
      hardwareModel: body.hardwareModel || profile.hardwareModel || 'Android Phone',
      osVersion: profile.androidVersion || body.osVersion || 'Android 14',
      sdkInt: profile.sdkInt || body.sdkInt || 34,
      agentVersion: profile.agentVersion || body.agentVersion || '1.0.0',
      provisioningMode: verifiedMode,
      enrollmentStatus: 'ENROLLED',
      healthStatus: 'HEALTHY',
      capabilityProfile: profile,
      lastSeenAt: new Date().toISOString(),
      enrolledAt: new Date().toISOString(),
      secretHash
    };

    db.devices.set(deviceId, deviceRecord);

    db.auditRecords.push({
      id: generateUuid(),
      familyId: session.familyId,
      actorId: deviceId,
      actorType: 'DEVICE',
      action: 'DEVICE_ENROLLED',
      targetResource: `device:${deviceId}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    const deviceJwt = signJwt({
      sub: deviceId,
      family_id: session.familyId,
      role: 'ENROLLED_DEVICE',
      mode: verifiedMode
    }, 86400 * 365);

    return {
      status: 200,
      body: {
        deviceId,
        familyId: session.familyId,
        deviceJwt,
        deviceSecret,
        provisioningMode: verifiedMode,
        enrolledAt: deviceRecord.enrolledAt
      }
    };
  },

  getDevices(familyId: string, authHeader?: string): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/devices`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid || tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: `Cannot access devices for family ${familyId}`,
          instance: `/v1/devices`
        }
      };
    }

    const familyDevices = Array.from(db.devices.values()).filter(d => d.familyId === familyId);

    return {
      status: 200,
      body: familyDevices.map(d => ({
        id: d.id,
        familyId: d.familyId,
        childId: d.childId,
        deviceName: d.deviceName,
        hardwareModel: d.hardwareModel,
        osVersion: d.osVersion,
        sdkInt: d.sdkInt,
        provisioningMode: d.provisioningMode,
        enrollmentStatus: d.enrollmentStatus,
        healthStatus: d.healthStatus,
        lastSeenAt: d.lastSeenAt,
        capabilityProfile: d.capabilityProfile
      }))
    };
  },

  submitHeartbeat(
    deviceId: string,
    body: {
      batteryPercent?: number;
      isCharging?: boolean;
      currentPolicyVersion?: number;
      permissionUsageStatsActive?: boolean;
      permissionVpnActive?: boolean;
      filterEngineStatus?: string;
    },
    deviceAuthHeader?: string
  ): { status: number; body: any } {
    if (!deviceAuthHeader || !deviceAuthHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Device Authentication Required',
          status: 401,
          detail: 'Bearer device token missing',
          instance: `/v1/devices/${deviceId}/heartbeat`
        }
      };
    }

    const token = deviceAuthHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid || tokenResult.claims.sub !== deviceId) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_DEVICE_TOKEN',
          title: 'Invalid Device Token',
          status: 401,
          detail: 'Token does not match device identity or signature is invalid',
          instance: `/v1/devices/${deviceId}/heartbeat`
        }
      };
    }

    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_REVOKED',
          title: 'Device Credentials Revoked',
          status: 401,
          detail: 'Device enrollment has been revoked by parent. API calls denied.',
          instance: `/v1/devices/${deviceId}/heartbeat`
        }
      };
    }

    let derivedHealth: 'HEALTHY' | 'DEGRADED' = 'HEALTHY';
    if (body.permissionUsageStatsActive === false) {
      derivedHealth = 'DEGRADED';
    }

    device.lastSeenAt = new Date().toISOString();
    device.healthStatus = derivedHealth;

    return {
      status: 200,
      body: {
        healthStatus: derivedHealth,
        policyUpdateAvailable: false,
        latestPolicyVersion: 14,
        serverTimestamp: new Date().toISOString()
      }
    };
  },

  unpairDevice(deviceId: string, authHeader?: string): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Guardian Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/devices/${deviceId}/enrollment`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid',
          instance: `/v1/devices/${deviceId}/enrollment`
        }
      };
    }

    const device = db.devices.get(deviceId);
    if (!device) {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_NOT_FOUND',
          title: 'Device Not Found',
          status: 404,
          detail: `Device ${deviceId} does not exist`,
          instance: `/v1/devices/${deviceId}/enrollment`
        }
      };
    }

    if (device.familyId !== tokenResult.claims.family_id) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: `Cannot unpair device belonging to foreign family`,
          instance: `/v1/devices/${deviceId}/enrollment`
        }
      };
    }

    device.enrollmentStatus = 'REVOKED';
    device.healthStatus = 'REVOKED';

    db.auditRecords.push({
      id: generateUuid(),
      familyId: device.familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: 'DEVICE_UNPAIRED',
      targetResource: `device:${deviceId}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 200,
      body: {
        status: 'REVOKED',
        deviceId,
        revokedAt: new Date().toISOString(),
        message: 'Device enrollment and credentials successfully revoked.'
      }
    };
  },

  // =========================================================================
  // MILESTONE 4: POLICY MANAGEMENT & APP RULES
  // =========================================================================

  getPolicy(familyId: string, childId: string, authHeader?: string): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    if (tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot access policy belonging to another family tenant',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    let versions = db.policyVersions.get(childId);
    if (!versions || versions.length === 0) {
      // Initialize Version 1 with default safety baseline
      const defaultPayload = buildDefaultPolicyPayload();
      const checksum = sha256Hex(JSON.stringify(defaultPayload));
      const v1: PolicyVersionRecord = {
        id: generateUuid(),
        familyId,
        childId,
        version: 1,
        schemaVersion: '1.0',
        policyPayload: defaultPayload,
        checksumSha256: checksum,
        createdByParentId: tokenResult.claims.sub,
        createdAt: new Date().toISOString()
      };
      versions = [v1];
      db.policyVersions.set(childId, versions);

      db.auditRecords.push({
        id: generateUuid(),
        familyId,
        actorId: tokenResult.claims.sub,
        actorType: 'PARENT',
        action: 'POLICY_INITIALIZED',
        targetResource: `child:${childId}:policy:v1`,
        outcome: 'SUCCESS',
        timestamp: new Date().toISOString()
      });
    }

    const latest = versions[versions.length - 1];
    return {
      status: 200,
      body: latest
    };
  },

  updatePolicy(
    familyId: string,
    childId: string,
    updates: Partial<PolicyPayload>,
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    if (tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot update policy belonging to another family tenant',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    // Input Validation
    if (updates.dailyTotalLimitMinutes !== undefined && updates.dailyTotalLimitMinutes < 0) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Invalid Daily Limit',
          status: 400,
          detail: 'dailyTotalLimitMinutes cannot be negative',
          instance: `/v1/families/${familyId}/children/${childId}/policy`
        }
      };
    }

    let versions = db.policyVersions.get(childId);
    if (!versions || versions.length === 0) {
      // Create v1 first
      this.getPolicy(familyId, childId, authHeader);
      versions = db.policyVersions.get(childId)!;
    }

    const latest = versions[versions.length - 1];
    const prevPayload = latest.policyPayload;

    // CONFLICT RESOLUTION: Mandatory blocks cannot be unblocked
    let resolvedAppRules = prevPayload.appRules.map((rule) => ({ ...rule }));
    if (updates.appRules) {
      for (const updatedRule of updates.appRules) {
        const existingIdx = resolvedAppRules.findIndex(
          (r) => r.packageName === updatedRule.packageName
        );
        if (existingIdx >= 0) {
          const existing = resolvedAppRules[existingIdx];
          if (existing.mandatory && updatedRule.blocked === false) {
            // Cannot unblock mandatory block! Retain blocked=true
            resolvedAppRules[existingIdx] = {
              ...existing,
              ...updatedRule,
              blocked: true,
              mandatory: true
            };
          } else {
            resolvedAppRules[existingIdx] = { ...existing, ...updatedRule };
          }
        } else {
          resolvedAppRules.push(updatedRule);
        }
      }
    }

    const mergedPayload: PolicyPayload = {
      dailyTotalLimitMinutes:
        updates.dailyTotalLimitMinutes !== undefined
          ? updates.dailyTotalLimitMinutes
          : prevPayload.dailyTotalLimitMinutes,
      categoryLimits: {
        ...prevPayload.categoryLimits,
        ...(updates.categoryLimits || {})
      },
      appRules: resolvedAppRules,
      bedtimeSchedule: {
        ...prevPayload.bedtimeSchedule,
        ...(updates.bedtimeSchedule || {})
      },
      instantLockActive:
        updates.instantLockActive !== undefined
          ? updates.instantLockActive
          : prevPayload.instantLockActive,
      instantLockReason:
        updates.instantLockReason !== undefined
          ? updates.instantLockReason
          : prevPayload.instantLockReason
    };

    const nextVersionNumber = latest.version + 1;
    const checksum = sha256Hex(JSON.stringify(mergedPayload));

    const newVersion: PolicyVersionRecord = {
      id: generateUuid(),
      familyId,
      childId,
      version: nextVersionNumber,
      schemaVersion: '1.0',
      policyPayload: mergedPayload,
      checksumSha256: checksum,
      createdByParentId: tokenResult.claims.sub,
      createdAt: new Date().toISOString()
    };

    versions.push(newVersion);

    db.auditRecords.push({
      id: generateUuid(),
      familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: 'POLICY_UPDATED',
      targetResource: `child:${childId}:policy:v${nextVersionNumber}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 200,
      body: newVersion
    };
  },

  getDevicePolicy(deviceId: string, authHeader?: string): { status: number; body: any } {
    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_REVOKED',
          title: 'Device Credentials Revoked',
          status: 401,
          detail: 'Device enrollment has been revoked. Policy sync rejected.',
          instance: `/v1/devices/${deviceId}/policy`
        }
      };
    }

    // Identify child for this device
    let childId = device.childId;
    if (!childId) {
      const familyChildren = db.children.get(device.familyId);
      if (familyChildren && familyChildren.length > 0) {
        childId = familyChildren[0].id;
      }
    }

    if (!childId) {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/CHILD_NOT_FOUND',
          title: 'Child Profile Not Assigned',
          status: 404,
          detail: 'No child profile is associated with this device',
          instance: `/v1/devices/${deviceId}/policy`
        }
      };
    }

    let versions = db.policyVersions.get(childId);
    if (!versions || versions.length === 0) {
      const defaultPayload = buildDefaultPolicyPayload();
      const checksum = sha256Hex(JSON.stringify(defaultPayload));
      const v1: PolicyVersionRecord = {
        id: generateUuid(),
        familyId: device.familyId,
        childId,
        version: 1,
        schemaVersion: '1.0',
        policyPayload: defaultPayload,
        checksumSha256: checksum,
        createdByParentId: 'SYSTEM_BOOTSTRAP',
        createdAt: new Date().toISOString()
      };
      versions = [v1];
      db.policyVersions.set(childId, versions);
    }

    const latest = versions[versions.length - 1];
    const isBedtime = isBedtimeActive(latest.policyPayload.bedtimeSchedule);

    return {
      status: 200,
      body: {
        deviceId,
        childId,
        version: latest.version,
        checksumSha256: latest.checksumSha256,
        policyPayload: latest.policyPayload,
        scheduleEvaluation: {
          isBedtimeActive: isBedtime,
          instantLockActive: latest.policyPayload.instantLockActive,
          lockReason: latest.policyPayload.instantLockActive
            ? latest.policyPayload.instantLockReason || 'Guardian Emergency Lock'
            : isBedtime
            ? 'Bedtime schedule in effect'
            : null
        },
        syncedAt: new Date().toISOString()
      }
    };
  },

  acknowledgeDevicePolicy(
    deviceId: string,
    body: {
      version: number;
      enforcementState: 'ENFORCED' | 'ACKNOWLEDGED' | 'DEGRADED' | 'UNSUPPORTED';
      degradedReason?: string;
    },
    authHeader?: string
  ): { status: number; body: any } {
    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_REVOKED',
          title: 'Device Credentials Revoked',
          status: 401,
          detail: 'Device enrollment has been revoked. Acknowledgement rejected.',
          instance: `/v1/devices/${deviceId}/policy-ack`
        }
      };
    }

    const statusRecord: DevicePolicyStatusRecord = {
      deviceId,
      appliedVersion: body.version,
      enforcementState: body.enforcementState,
      lastSyncedAt: new Date().toISOString(),
      degradedReason: body.degradedReason
    };
    db.devicePolicyStatus.set(deviceId, statusRecord);

    db.auditRecords.push({
      id: generateUuid(),
      familyId: device.familyId,
      actorId: `device:${deviceId}`,
      actorType: 'DEVICE',
      action: 'POLICY_ACKNOWLEDGED',
      targetResource: `device:${deviceId}:v${body.version}:${body.enforcementState}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 200,
      body: {
        status: 'ACKNOWLEDGED',
        deviceId,
        version: body.version,
        enforcementState: body.enforcementState,
        acknowledgedAt: new Date().toISOString()
      }
    };
  },

  setInstantLock(
    deviceId: string,
    body: { locked: boolean; reason?: string },
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/devices/${deviceId}/lock`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/devices/${deviceId}/lock`
        }
      };
    }

    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_NOT_FOUND',
          title: 'Device Not Found',
          status: 404,
          detail: 'Device does not exist or has been revoked',
          instance: `/v1/devices/${deviceId}/lock`
        }
      };
    }

    if (device.familyId !== tokenResult.claims.family_id) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot lock device belonging to foreign family',
          instance: `/v1/devices/${deviceId}/lock`
        }
      };
    }

    let childId = device.childId;
    if (!childId) {
      const familyChildren = db.children.get(device.familyId);
      if (familyChildren && familyChildren.length > 0) {
        childId = familyChildren[0].id;
      }
    }

    if (!childId) {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/CHILD_NOT_FOUND',
          title: 'Child Not Found',
          status: 404,
          detail: 'No child profile is associated with this device',
          instance: `/v1/devices/${deviceId}/lock`
        }
      };
    }

    const updateRes = this.updatePolicy(
      device.familyId,
      childId,
      {
        instantLockActive: body.locked,
        instantLockReason: body.locked ? body.reason || 'Guardian Instant Lock' : undefined
      },
      authHeader
    );

    db.auditRecords.push({
      id: generateUuid(),
      familyId: device.familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: body.locked ? 'INSTANT_LOCK_ENGAGED' : 'INSTANT_LOCK_RELEASED',
      targetResource: `device:${deviceId}:child:${childId}`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 200,
      body: {
        deviceId,
        instantLockActive: body.locked,
        policyVersion: updateRes.body.version,
        message: body.locked ? 'Device locked immediately by guardian' : 'Instant lock released'
      }
    };
  },

  // =========================================================================
  // MILESTONE 5: REQUESTS & APPROVALS (C07, C08, P28–P31)
  // =========================================================================

  createExtraTimeRequest(
    deviceId: string,
    body: {
      packageName: string;
      appName?: string;
      requestedMinutes: number;
      reason?: string;
    },
    deviceAuthHeader?: string
  ): { status: number; body: any } {
    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_REVOKED',
          title: 'Device Credentials Revoked',
          status: 401,
          detail: 'Device enrollment has been revoked. Requests denied.',
          instance: `/v1/devices/${deviceId}/extra-time-requests`
        }
      };
    }

    if (!body.packageName || body.packageName.trim() === '') {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Package Name Required',
          status: 400,
          detail: 'Valid application package name is required',
          instance: `/v1/devices/${deviceId}/extra-time-requests`
        }
      };
    }

    if (!body.requestedMinutes || body.requestedMinutes <= 0 || body.requestedMinutes > 180) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Invalid Requested Duration',
          status: 400,
          detail: 'Requested minutes must be between 1 and 180 minutes',
          instance: `/v1/devices/${deviceId}/extra-time-requests`
        }
      };
    }

    // Identify child ID
    let childId = device.childId;
    if (!childId) {
      const familyChildren = db.children.get(device.familyId);
      if (familyChildren && familyChildren.length > 0) {
        childId = familyChildren[0].id;
      }
    }

    const now = Date.now();

    // REQUEST DEDUPLICATION (FR-024 / UI-010)
    // Check if there is an active pending request for the same device and package
    for (const req of db.extraTimeRequests.values()) {
      if (
        req.deviceId === deviceId &&
        req.packageName === body.packageName &&
        req.status === 'PENDING'
      ) {
        if (new Date(req.expiresAt).getTime() > now) {
          return {
            status: 409,
            body: {
              type: 'https://api.familyguard.internal/errors/REQUEST_ALREADY_PENDING',
              title: 'Request Already Pending',
              status: 409,
              detail: `An active request for ${body.appName || body.packageName} is already pending parent review`,
              instance: `/v1/devices/${deviceId}/extra-time-requests`,
              existingRequestId: req.id,
              expiresAt: req.expiresAt
            }
          };
        } else {
          // Expire the old request
          req.status = 'EXPIRED';
        }
      }
    }

    const requestId = generateUuid();
    const expiresAt = new Date(now + 15 * 60 * 1000).toISOString(); // 15-minute TTL

    const newRequest: ExtraTimeRequestRecord = {
      id: requestId,
      familyId: device.familyId,
      childId: childId || 'unknown_child',
      deviceId,
      packageName: body.packageName,
      appName: body.appName || body.packageName,
      requestedMinutes: body.requestedMinutes,
      reason: body.reason,
      status: 'PENDING',
      requestedAt: new Date(now).toISOString(),
      expiresAt
    };

    db.extraTimeRequests.set(requestId, newRequest);

    db.auditRecords.push({
      id: generateUuid(),
      familyId: device.familyId,
      actorId: `device:${deviceId}`,
      actorType: 'DEVICE',
      action: 'EXTRA_TIME_REQUESTED',
      targetResource: `request:${requestId}:app:${body.packageName}:${body.requestedMinutes}m`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 201,
      body: {
        id: requestId,
        status: 'PENDING',
        packageName: newRequest.packageName,
        appName: newRequest.appName,
        requestedMinutes: newRequest.requestedMinutes,
        expiresAt: newRequest.expiresAt,
        ttlSeconds: 900
      }
    };
  },

  getFamilyRequests(
    familyId: string,
    authHeader?: string,
    statusFilter?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/families/${familyId}/extra-time-requests`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/families/${familyId}/extra-time-requests`
        }
      };
    }

    if (tokenResult.claims.family_id !== familyId) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot access requests for a foreign family tenant',
          instance: `/v1/families/${familyId}/extra-time-requests`
        }
      };
    }

    const now = Date.now();
    const familyRequests: ExtraTimeRequestRecord[] = [];

    for (const req of db.extraTimeRequests.values()) {
      if (req.familyId === familyId) {
        // Auto-expire past TTL requests
        if (req.status === 'PENDING' && new Date(req.expiresAt).getTime() < now) {
          req.status = 'EXPIRED';
        }

        if (!statusFilter || req.status === statusFilter) {
          familyRequests.push({ ...req });
        }
      }
    }

    // Sort newest first
    familyRequests.sort(
      (a, b) => new Date(b.requestedAt).getTime() - new Date(a.requestedAt).getTime()
    );

    return {
      status: 200,
      body: {
        familyId,
        count: familyRequests.length,
        requests: familyRequests
      }
    };
  },

  decideExtraTimeRequest(
    requestId: string,
    body: {
      decision: 'APPROVE' | 'REJECT';
      minutesGranted?: number;
      note?: string;
      biometricVerified?: boolean;
    },
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    const request = db.extraTimeRequests.get(requestId);
    if (!request) {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/REQUEST_NOT_FOUND',
          title: 'Request Not Found',
          status: 404,
          detail: `Extra time request ${requestId} does not exist`,
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    // CROSS-TENANT ISOLATION
    if (request.familyId !== tokenResult.claims.family_id) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot decide extra time request belonging to foreign family',
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    const now = Date.now();

    // EXPIRED REQUEST REJECTION
    if (new Date(request.expiresAt).getTime() < now) {
      request.status = 'EXPIRED';
      return {
        status: 410,
        body: {
          type: 'https://api.familyguard.internal/errors/REQUEST_EXPIRED',
          title: 'Request Expired',
          status: 410,
          detail: 'This request has expired and cannot be approved',
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    if (request.status !== 'PENDING') {
      return {
        status: 409,
        body: {
          type: 'https://api.familyguard.internal/errors/REQUEST_ALREADY_DECIDED',
          title: 'Request Already Decided',
          status: 409,
          detail: `Request has already been marked as ${request.status}`,
          instance: `/v1/extra-time-requests/${requestId}/decision`
        }
      };
    }

    if (body.decision === 'APPROVE') {
      const minutesGranted = body.minutesGranted || request.requestedMinutes;
      request.status = 'APPROVED';
      request.decidedAt = new Date(now).toISOString();
      request.decidedByParentId = tokenResult.claims.sub;
      request.decisionNote = body.note;

      // Create Signed Ephemeral Grant (Expires at end of current day)
      const grantId = generateUuid();
      const grantExpiresAt = new Date(now + 24 * 60 * 60 * 1000).toISOString();
      const grantSignature = hmacSha256Base64Url(
        JWT_SECRET,
        `${request.deviceId}.${request.packageName}.${minutesGranted}.${now}`
      );

      const grant: ExtraTimeGrantRecord = {
        id: grantId,
        familyId: request.familyId,
        childId: request.childId,
        deviceId: request.deviceId,
        requestId: request.id,
        packageName: request.packageName,
        appName: request.appName,
        minutesGranted,
        grantedByParentId: tokenResult.claims.sub,
        grantedAt: new Date(now).toISOString(),
        expiresAt: grantExpiresAt,
        grantSignature,
        isBonusTime: false
      };

      const existingGrants = db.extraTimeGrants.get(request.deviceId) || [];
      existingGrants.push(grant);
      db.extraTimeGrants.set(request.deviceId, existingGrants);

      db.auditRecords.push({
        id: generateUuid(),
        familyId: request.familyId,
        actorId: tokenResult.claims.sub,
        actorType: 'PARENT',
        action: 'EXTRA_TIME_APPROVED',
        targetResource: `request:${requestId}:grant:${grantId}:${minutesGranted}m`,
        outcome: 'SUCCESS',
        timestamp: new Date().toISOString()
      });

      return {
        status: 200,
        body: {
          status: 'APPROVED',
          requestId: request.id,
          grant: {
            id: grant.id,
            minutesGranted: grant.minutesGranted,
            packageName: grant.packageName,
            expiresAt: grant.expiresAt,
            grantSignature: grant.grantSignature
          },
          message: `Approved ${minutesGranted} minutes of extra time for ${request.appName}`
        }
      };
    } else {
      request.status = 'REJECTED';
      request.decidedAt = new Date(now).toISOString();
      request.decidedByParentId = tokenResult.claims.sub;
      request.decisionNote = body.note;

      db.auditRecords.push({
        id: generateUuid(),
        familyId: request.familyId,
        actorId: tokenResult.claims.sub,
        actorType: 'PARENT',
        action: 'EXTRA_TIME_REJECTED',
        targetResource: `request:${requestId}`,
        outcome: 'SUCCESS',
        timestamp: new Date().toISOString()
      });

      return {
        status: 200,
        body: {
          status: 'REJECTED',
          requestId: request.id,
          message: 'Extra time request rejected'
        }
      };
    }
  },

  createDirectGrant(
    deviceId: string,
    body: {
      minutesGranted: number;
      packageName?: string;
      appName?: string;
      note?: string;
    },
    authHeader?: string
  ): { status: number; body: any } {
    if (!authHeader || !authHeader.startsWith('Bearer ')) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/UNAUTHORIZED',
          title: 'Authentication Required',
          status: 401,
          detail: 'Bearer token missing or malformed',
          instance: `/v1/devices/${deviceId}/extra-time-grants`
        }
      };
    }

    const token = authHeader.substring(7);
    const tokenResult = verifyJwt(token);
    if (!tokenResult.valid) {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/INVALID_TOKEN',
          title: 'Invalid Token',
          status: 401,
          detail: 'Token invalid or expired',
          instance: `/v1/devices/${deviceId}/extra-time-grants`
        }
      };
    }

    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 404,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_NOT_FOUND',
          title: 'Device Not Found',
          status: 404,
          detail: 'Device does not exist or has been revoked',
          instance: `/v1/devices/${deviceId}/extra-time-grants`
        }
      };
    }

    if (device.familyId !== tokenResult.claims.family_id) {
      return {
        status: 403,
        body: {
          type: 'https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN',
          title: 'Cross-Tenant Access Forbidden',
          status: 403,
          detail: 'Cannot issue grant to foreign family device',
          instance: `/v1/devices/${deviceId}/extra-time-grants`
        }
      };
    }

    if (!body.minutesGranted || body.minutesGranted <= 0 || body.minutesGranted > 360) {
      return {
        status: 400,
        body: {
          type: 'https://api.familyguard.internal/errors/VALIDATION_FAILED',
          title: 'Invalid Minutes',
          status: 400,
          detail: 'Bonus minutes must be between 1 and 360',
          instance: `/v1/devices/${deviceId}/extra-time-grants`
        }
      };
    }

    let childId = device.childId;
    if (!childId) {
      const familyChildren = db.children.get(device.familyId);
      if (familyChildren && familyChildren.length > 0) {
        childId = familyChildren[0].id;
      }
    }

    const now = Date.now();
    const grantId = generateUuid();
    const grantExpiresAt = new Date(now + 24 * 60 * 60 * 1000).toISOString();
    const grantSignature = hmacSha256Base64Url(
      JWT_SECRET,
      `${deviceId}.${body.packageName || 'ALL'}.${body.minutesGranted}.${now}`
    );

    const grant: ExtraTimeGrantRecord = {
      id: grantId,
      familyId: device.familyId,
      childId: childId || 'unknown_child',
      deviceId,
      packageName: body.packageName,
      appName: body.appName || (body.packageName ? body.packageName : 'All Applications (Overall Screen Time)'),
      minutesGranted: body.minutesGranted,
      grantedByParentId: tokenResult.claims.sub,
      grantedAt: new Date(now).toISOString(),
      expiresAt: grantExpiresAt,
      grantSignature,
      isBonusTime: true
    };

    const existingGrants = db.extraTimeGrants.get(deviceId) || [];
    existingGrants.push(grant);
    db.extraTimeGrants.set(deviceId, existingGrants);

    db.auditRecords.push({
      id: generateUuid(),
      familyId: device.familyId,
      actorId: tokenResult.claims.sub,
      actorType: 'PARENT',
      action: 'BONUS_TIME_GRANTED',
      targetResource: `device:${deviceId}:grant:${grantId}:${body.minutesGranted}m`,
      outcome: 'SUCCESS',
      timestamp: new Date().toISOString()
    });

    return {
      status: 201,
      body: {
        id: grant.id,
        minutesGranted: grant.minutesGranted,
        packageName: grant.packageName,
        appName: grant.appName,
        expiresAt: grant.expiresAt,
        grantSignature: grant.grantSignature,
        message: `Successfully granted ${body.minutesGranted} bonus minutes to ${device.deviceName}`
      }
    };
  },

  getActiveGrants(deviceId: string, authHeader?: string): { status: number; body: any } {
    const device = db.devices.get(deviceId);
    if (!device || device.enrollmentStatus === 'REVOKED') {
      return {
        status: 401,
        body: {
          type: 'https://api.familyguard.internal/errors/DEVICE_REVOKED',
          title: 'Device Credentials Revoked',
          status: 401,
          detail: 'Device enrollment has been revoked. Grants denied.',
          instance: `/v1/devices/${deviceId}/active-grants`
        }
      };
    }

    const now = Date.now();
    const grants = db.extraTimeGrants.get(deviceId) || [];
    const activeGrants = grants.filter((g) => new Date(g.expiresAt).getTime() > now);

    const totalBonusMinutes = activeGrants.reduce((sum, g) => sum + g.minutesGranted, 0);

    return {
      status: 200,
      body: {
        deviceId,
        activeCount: activeGrants.length,
        totalBonusMinutes,
        grants: activeGrants
      }
    };
  }
};

export function buildDefaultPolicyPayload(): PolicyPayload {
  return {
    dailyTotalLimitMinutes: 120,
    categoryLimits: {
      GAMES: 45,
      SOCIAL: 30,
      ENTERTAINMENT: 60,
      EDUCATION: 120
    },
    appRules: [
      {
        packageName: 'com.roblox.client',
        appName: 'Roblox',
        category: 'GAMES',
        limitMinutes: 45,
        blocked: false
      },
      {
        packageName: 'com.zhiliaoapp.musically',
        appName: 'TikTok',
        category: 'SOCIAL',
        blocked: true,
        mandatory: false
      },
      {
        packageName: 'com.google.android.youtube',
        appName: 'YouTube',
        category: 'ENTERTAINMENT',
        limitMinutes: 60,
        blocked: false
      },
      {
        packageName: 'org.khanacademy.android',
        appName: 'Khan Academy',
        category: 'EDUCATION',
        limitMinutes: 120,
        blocked: false
      },
      {
        packageName: 'com.instagram.android',
        appName: 'Instagram',
        category: 'SOCIAL',
        limitMinutes: 30,
        blocked: false
      },
      {
        packageName: 'com.gambling.casino',
        appName: 'Casino & Betting',
        category: 'GAMES',
        blocked: true,
        mandatory: true
      }
    ],
    bedtimeSchedule: {
      enabled: true,
      weekday: { start: '21:00', end: '07:00' },
      weekend: { start: '22:30', end: '08:00' }
    },
    instantLockActive: false
  };
}

export function isBedtimeActive(schedule: BedtimeSchedule, now = new Date()): boolean {
  if (!schedule.enabled) return false;
  const day = now.getDay(); // 0 is Sunday, 5 is Friday, 6 is Saturday
  const isWeekendNight = day === 5 || day === 6;
  const activeWindow = isWeekendNight ? schedule.weekend : schedule.weekday;

  const currentMinutes = now.getHours() * 60 + now.getMinutes();
  const [startH, startM] = activeWindow.start.split(':').map(Number);
  const [endH, endM] = activeWindow.end.split(':').map(Number);
  const startMinutes = startH * 60 + startM;
  const endMinutes = endH * 60 + endM;

  if (startMinutes > endMinutes) {
    // Crosses midnight, e.g. 21:00 (1260) to 07:00 (420)
    return currentMinutes >= startMinutes || currentMinutes < endMinutes;
  } else {
    return currentMinutes >= startMinutes && currentMinutes < endMinutes;
  }
}

