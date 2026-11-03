-- FamilyGuard PostgreSQL 16 Initial Relational Schema
-- Migration: V1__init_schema.sql
-- Description: Establishes families, parent accounts, child profiles, devices, pairing, policies, events, and audit ledger.

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- 1. Tenant Families
CREATE TABLE families (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. Guardian Parent Accounts
CREATE TABLE parent_accounts (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    email VARCHAR(255) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'PRIMARY_GUARDIAN', -- PRIMARY_GUARDIAN, SECONDARY_GUARDIAN
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    mfa_secret VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_parents_family ON parent_accounts(family_id);
CREATE INDEX idx_parents_email ON parent_accounts(email);

-- 3. Child Profiles
CREATE TABLE child_profiles (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    display_name VARCHAR(100) NOT NULL,
    age_band VARCHAR(20) NOT NULL, -- UNDER_9, 9_TO_12, 13_TO_15, 16_PLUS
    avatar_id VARCHAR(50) NOT NULL DEFAULT 'avatar_default',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_children_family ON child_profiles(family_id);

-- 4. Enrolled Child Devices
CREATE TABLE devices (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    child_id UUID REFERENCES child_profiles(id) ON DELETE SET NULL,
    device_name VARCHAR(100) NOT NULL,
    hardware_model VARCHAR(100) NOT NULL,
    os_version VARCHAR(50) NOT NULL,
    sdk_int INT NOT NULL,
    agent_version VARCHAR(50) NOT NULL,
    provisioning_mode VARCHAR(40) NOT NULL, -- STANDARD_COMPANION, DEVICE_OWNER, PROFILE_OWNER
    enrollment_status VARCHAR(40) NOT NULL, -- ENROLLED, SETUP_INCOMPLETE, REVOKED, DECOMMISSIONED
    capability_profile JSONB NOT NULL,     -- Verified hardware and API flags
    device_secret_hash VARCHAR(255) NOT NULL,
    last_seen_at TIMESTAMPTZ,
    health_status VARCHAR(30) NOT NULL DEFAULT 'SETUP_INCOMPLETE', -- HEALTHY, DEGRADED, OFFLINE, REVOKED
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_devices_family ON devices(family_id);
CREATE INDEX idx_devices_child ON devices(child_id);

-- 5. One-Time Ephemeral Pairing Sessions
CREATE TABLE pairing_sessions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    child_id UUID REFERENCES child_profiles(id) ON DELETE SET NULL,
    token_hash VARCHAR(255) UNIQUE NOT NULL,
    created_by_parent_id UUID NOT NULL REFERENCES parent_accounts(id),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    claimed_by_device_id UUID REFERENCES devices(id),
    attempts INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_pairing_lookup ON pairing_sessions(token_hash, expires_at);

-- 6. Versioned Immutable Policies
CREATE TABLE policy_versions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    version INT NOT NULL,
    schema_version VARCHAR(20) NOT NULL DEFAULT '1.0',
    policy_payload JSONB NOT NULL,
    checksum_sha256 VARCHAR(64) NOT NULL,
    created_by_parent_id UUID REFERENCES parent_accounts(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(family_id, version)
);
CREATE INDEX idx_policy_versions ON policy_versions(family_id, version DESC);

-- 7. Device Policy Acknowledgement State
CREATE TABLE device_policy_status (
    device_id UUID PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE,
    acknowledged_version INT NOT NULL,
    applied_version INT NOT NULL,
    effective_status VARCHAR(40) NOT NULL, -- APPLIED, DEGRADED, UNSUPPORTED_OVERRIDE
    degraded_reasons JSONB,
    acknowledged_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 8. Device Events (Idempotent Ingestion with Transactional Outbox)
CREATE TABLE device_events (
    id UUID PRIMARY KEY, -- Provided by agent (UUIDv4)
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    event_type VARCHAR(60) NOT NULL, -- APP_INSTALLED, APP_UNINSTALLED, PERMISSION_REVOKED, HEALTH_HEARTBEAT
    dedupe_key VARCHAR(255) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_late BOOLEAN NOT NULL DEFAULT FALSE,
    payload JSONB NOT NULL,
    UNIQUE(device_id, dedupe_key)
);
CREATE INDEX idx_device_events_feed ON device_events(family_id, occurred_at DESC);

-- 9. App Inventory Snapshots
CREATE TABLE app_inventory_snapshots (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    inventory_version INT NOT NULL,
    package_name VARCHAR(255) NOT NULL,
    app_label VARCHAR(255) NOT NULL,
    version_name VARCHAR(100),
    is_system_app BOOLEAN NOT NULL DEFAULT FALSE,
    first_detected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(device_id, package_name)
);
CREATE INDEX idx_inventory_device ON app_inventory_snapshots(device_id);

-- 10. Temporary Extra-Time Grants
CREATE TABLE extra_time_grants (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    package_name VARCHAR(255) NOT NULL,
    granted_seconds INT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    approved_by UUID NOT NULL REFERENCES parent_accounts(id),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, EXPIRED, REVOKED
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_extra_time_active ON extra_time_grants(device_id, package_name, status);

-- 11. Immutable Audit Ledger
CREATE TABLE audit_records (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
    actor_id VARCHAR(100) NOT NULL,
    actor_type VARCHAR(30) NOT NULL, -- PARENT, DEVICE, SYSTEM
    action VARCHAR(80) NOT NULL,      -- PAIRING_CLAIMED, POLICY_PUBLISHED, EXTRA_TIME_GRANTED, CHILD_ADDED, DEVICE_UNPAIRED
    target_resource VARCHAR(100) NOT NULL,
    outcome VARCHAR(20) NOT NULL,     -- SUCCESS, REJECTED, FAILURE
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_audit_family ON audit_records(family_id, created_at DESC);
