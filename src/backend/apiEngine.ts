import crypto from 'crypto';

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

// In-Memory Multi-Tenant Store simulating PostgreSQL 16 state
class FamilyGuardDatabase {
  public families = new Map<string, FamilyRecord>();
  public parents = new Map<string, ParentAccountRecord>();
  public parentsByEmail = new Map<string, string>(); // email -> parentId
  public children = new Map<string, ChildRecord[]>(); // familyId -> children
  public devices = new Map<string, DeviceRecord>();
  public pairingSessions = new Map<string, PairingSessionRecord>();
  public pairingByTokenHash = new Map<string, string>(); // tokenHash -> sessionId
  public auditRecords: AuditRecord[] = [];

  public clear() {
    this.families.clear();
    this.parents.clear();
    this.parentsByEmail.clear();
    this.children.clear();
    this.devices.clear();
    this.pairingSessions.clear();
    this.pairingByTokenHash.clear();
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

  const encodedHeader = Buffer.from(JSON.stringify(header)).toString('base64url');
  const encodedPayload = Buffer.from(JSON.stringify(fullPayload)).toString('base64url');
  const signature = crypto
    .createHmac('sha256', JWT_SECRET)
    .update(`${encodedHeader}.${encodedPayload}`)
    .digest('base64url');

  return `${encodedHeader}.${encodedPayload}.${signature}`;
}

export function verifyJwt(token: string): { valid: boolean; claims?: any; error?: string } {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return { valid: false, error: 'Malformed token' };

    const [header, payload, sig] = parts;
    const expectedSig = crypto
      .createHmac('sha256', JWT_SECRET)
      .update(`${header}.${payload}`)
      .digest('base64url');

    if (sig !== expectedSig) return { valid: false, error: 'Invalid signature' };

    const claims = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    if (claims.exp && claims.exp < Math.floor(Date.now() / 1000)) {
      return { valid: false, error: 'Token expired' };
    }

    return { valid: true, claims };
  } catch (err: any) {
    return { valid: false, error: err.message };
  }
}

export function hashPassword(password: string): string {
  return crypto.createHash('sha256').update(`salt-${password}`).digest('hex');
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

    const familyId = crypto.randomUUID();
    const parentId = crypto.randomUUID();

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
      id: crypto.randomUUID(),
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
        id: crypto.randomUUID(),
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
      id: crypto.randomUUID(),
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
      id: crypto.randomUUID(),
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
    const tokenHash = crypto.createHash('sha256').update(plainToken).digest('hex');
    const sessionId = crypto.randomUUID();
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
      id: crypto.randomUUID(),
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

    const inputHash = crypto.createHash('sha256').update(body.token.trim()).digest('hex');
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

    const deviceId = crypto.randomUUID();
    const deviceSecret = crypto.randomBytes(32).toString('hex');
    const secretHash = crypto.createHash('sha256').update(deviceSecret).digest('hex');

    session.usedAt = new Date().toISOString();
    session.claimedByDeviceId = deviceId;

    const profile = body.capabilityProfile || {};
    const verifiedMode = profile.isDeviceOwner ? 'DEVICE_OWNER' : 'STANDARD_COMPANION';

    const deviceRecord: DeviceRecord = {
      id: deviceId,
      familyId: session.familyId,
      childId: session.childId,
      deviceName: body.deviceName || 'Android Child Device',
      hardwareModel: body.hardwareModel || profile.hardwareModel || 'Android Phone',
      osVersion: profile.androidVersion || 'Android 14',
      sdkInt: profile.sdkInt || 34,
      agentVersion: profile.agentVersion || '1.0.0',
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
      id: crypto.randomUUID(),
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
      id: crypto.randomUUID(),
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
  }
};
