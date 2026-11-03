package com.familyguard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;

public class DeviceDtos {

    public record CreatePairingSessionRequest(
        String childId
    ) {}

    public record PairingSessionResponse(
        String sessionId,
        String token,           // 6-digit plain text for screen display
        String qrPayload,       // JSON or URI payload for QR scan
        long expiresInSeconds,  // 900 (15 minutes)
        Instant expiresAt
    ) {}

    public record ClaimEnrollmentRequest(
        @NotBlank(message = "Pairing token is required")
        String token,

        @NotBlank(message = "Device name is required")
        String deviceName,

        @NotBlank(message = "Hardware model is required")
        String hardwareModel,

        @NotNull(message = "Capability profile is required")
        Map<String, Object> capabilityProfile
    ) {}

    public record DeviceCredentialsResponse(
        String deviceId,
        String familyId,
        String deviceJwt,
        String deviceSecret,
        String provisioningMode,
        Instant enrolledAt
    ) {}

    public record HeartbeatRequest(
        int batteryPercent,
        boolean isCharging,
        int currentPolicyVersion,
        boolean permissionUsageStatsActive,
        boolean permissionVpnActive,
        boolean permissionNotificationsActive,
        String filterEngineStatus
    ) {}

    public record HeartbeatResponse(
        String healthStatus, // HEALTHY, DEGRADED, OFFLINE, REVOKED
        boolean policyUpdateAvailable,
        int latestPolicyVersion,
        Instant serverTimestamp
    ) {}

    public record DeviceDetailDto(
        String id,
        String familyId,
        String childId,
        String deviceName,
        String hardwareModel,
        String osVersion,
        int sdkInt,
        String provisioningMode,
        String enrollmentStatus,
        String healthStatus,
        Instant lastSeenAt,
        Map<String, Object> capabilityProfile
    ) {}
}
