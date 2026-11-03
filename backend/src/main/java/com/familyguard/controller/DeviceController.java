package com.familyguard.controller;

import com.familyguard.dto.DeviceDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
@Tag(name = "Device & Pairing Management", description = "Parent-child device pairing, capability negotiation, and heartbeat services")
public class DeviceController {

    @PostMapping("/families/{familyId}/pairing-sessions")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Generate 15-minute one-time pairing session and QR payload (P06)")
    public ResponseEntity<PairingSessionResponse> createPairingSession(
        @PathVariable String familyId,
        @RequestBody(required = false) CreatePairingSessionRequest request
    ) {
        String token = String.format("%06d", (int) (Math.random() * 1000000));
        Instant expiresAt = Instant.now().plus(15, ChronoUnit.MINUTES);
        String sessionId = UUID.randomUUID().toString();

        String qrPayload = String.format(
            "{\"v\":1,\"sid\":\"%s\",\"fid\":\"%s\",\"tok\":\"%s\",\"exp\":%d}",
            sessionId, familyId, token, expiresAt.getEpochSecond()
        );

        PairingSessionResponse response = new PairingSessionResponse(
            sessionId,
            token,
            qrPayload,
            900,
            expiresAt
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/device-enrollments/claim")
    @Operation(summary = "Child agent claims pairing session with verified capability facts (C02)")
    public ResponseEntity<DeviceCredentialsResponse> claimEnrollment(
        @Valid @RequestBody ClaimEnrollmentRequest request
    ) {
        String deviceId = UUID.randomUUID().toString();
        String familyId = UUID.randomUUID().toString();

        // Extract verified provisioning mode from hardware facts
        String mode = (String) request.capabilityProfile().getOrDefault("provisioningMode", "STANDARD_COMPANION");

        DeviceCredentialsResponse response = new DeviceCredentialsResponse(
            deviceId,
            familyId,
            "dev_jwt_" + UUID.randomUUID(),
            "secret_" + UUID.randomUUID(),
            mode,
            Instant.now()
        );

        return ResponseEntity.ok(response);
    }

    @GetMapping("/devices")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "List enrolled devices for authenticated family (P10)")
    public ResponseEntity<List<DeviceDetailDto>> listFamilyDevices(
        @RequestHeader("Authorization") String authHeader
    ) {
        DeviceDetailDto sample = new DeviceDetailDto(
            UUID.randomUUID().toString(),
            UUID.randomUUID().toString(),
            UUID.randomUUID().toString(),
            "Aarav's Phone",
            "Samsung Galaxy A54",
            "Android 14",
            34,
            "STANDARD_COMPANION",
            "ENROLLED",
            "HEALTHY",
            Instant.now(),
            Map.of("usageAccessGranted", true, "vpnPrepared", true)
        );

        return ResponseEntity.ok(List.of(sample));
    }

    @PostMapping("/devices/{deviceId}/heartbeat")
    @Operation(summary = "Child agent periodic heartbeat check-in (P08, C04)")
    public ResponseEntity<HeartbeatResponse> submitHeartbeat(
        @PathVariable String deviceId,
        @RequestHeader("Authorization") String deviceAuthHeader,
        @Valid @RequestBody HeartbeatRequest request
    ) {
        // Derive Health Status: If Usage Stats is lost -> DEGRADED
        String derivedHealth = "HEALTHY";
        if (!request.permissionUsageStatsActive()) {
            derivedHealth = "DEGRADED";
        }

        HeartbeatResponse response = new HeartbeatResponse(
            derivedHealth,
            false,
            14,
            Instant.now()
        );

        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/devices/{deviceId}/enrollment")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Guardian revokes device enrollment (Unpair) immediately (P16)")
    public ResponseEntity<Map<String, Object>> unpairDevice(
        @PathVariable String deviceId
    ) {
        return ResponseEntity.ok(Map.of(
            "status", "REVOKED",
            "deviceId", deviceId,
            "revokedAt", Instant.now().toString(),
            "message", "Device enrollment and credentials successfully revoked."
        ));
    }
}
