package com.familyguard.controller;

import com.familyguard.dto.FamilyDtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/families")
@Tag(name = "Family & Child Management", description = "Multi-tenant family workspace and child profile APIs")
@SecurityRequirement(name = "bearerAuth")
public class FamilyController {

    @PostMapping
    @Operation(summary = "Create family tenant workspace (P04)")
    public ResponseEntity<FamilyResponse> createFamily(@Valid @RequestBody CreateFamilyRequest request) {
        String familyId = UUID.randomUUID().toString();
        FamilyResponse response = new FamilyResponse(
            familyId,
            request.name(),
            Instant.now(),
            List.of(),
            List.of()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{familyId}/children")
    @Operation(summary = "Add child profile with privacy age band (P05)")
    public ResponseEntity<ChildSummaryDto> addChild(
        @PathVariable String familyId,
        @Valid @RequestBody AddChildRequest request
    ) {
        ChildSummaryDto response = new ChildSummaryDto(
            UUID.randomUUID().toString(),
            request.displayName(),
            request.ageBand(),
            request.avatarId() != null ? request.avatarId() : "avatar_default",
            Instant.now(),
            0
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{familyId}")
    @Operation(summary = "Get family details and members")
    public ResponseEntity<FamilyResponse> getFamily(@PathVariable String familyId) {
        FamilyResponse response = new FamilyResponse(
            familyId,
            "Family Workspace",
            Instant.now(),
            List.of(
                new ChildSummaryDto(UUID.randomUUID().toString(), "Aarav", "9_TO_12", "avatar_1", Instant.now(), 1)
            ),
            List.of(
                new MemberSummaryDto(UUID.randomUUID().toString(), "Parent Guardian", "parent@example.com", "PRIMARY_GUARDIAN")
            )
        );
        return ResponseEntity.ok(response);
    }
}
