package com.familyguard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;

public class FamilyDtos {

    public record CreateFamilyRequest(
        @NotBlank(message = "Family name is required")
        String name
    ) {}

    public record FamilyResponse(
        String id,
        String name,
        Instant createdAt,
        List<ChildSummaryDto> children,
        List<MemberSummaryDto> members
    ) {}

    public record AddChildRequest(
        @NotBlank(message = "Child display name is required")
        String displayName,

        @NotNull(message = "Age band is required")
        String ageBand, // UNDER_9, 9_TO_12, 13_TO_15, 16_PLUS

        String avatarId
    ) {}

    public record ChildSummaryDto(
        String id,
        String displayName,
        String ageBand,
        String avatarId,
        Instant createdAt,
        int enrolledDevicesCount
    ) {}

    public record MemberSummaryDto(
        String id,
        String fullName,
        String email,
        String role
    ) {}
}
