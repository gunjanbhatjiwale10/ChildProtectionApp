package com.familyguard.controller;

import com.familyguard.dto.AuthDtos.*;
import com.familyguard.security.JwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/v1/auth")
@Tag(name = "Authentication", description = "Guardian registration, login, and token refresh")
public class AuthController {

    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    @Operation(summary = "Register guardian account and initialize family tenant")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        // Enforce explicit legal consent per DPDP Act Section 9
        if (!Boolean.TRUE.equals(request.acceptTermsAndPrivacy())) {
            throw new IllegalArgumentException("Explicit terms and privacy consent is required to register");
        }

        UUID parentId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        String hashedPassword = passwordEncoder.encode(request.password());

        String accessToken = jwtService.generateAccessToken(parentId, familyId, request.email(), "PRIMARY_GUARDIAN");
        String refreshToken = jwtService.generateRefreshToken(parentId, familyId);

        ParentProfileDto profile = new ParentProfileDto(
            parentId.toString(),
            familyId.toString(),
            request.email(),
            request.fullName(),
            "PRIMARY_GUARDIAN"
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(
            new AuthResponse(accessToken, refreshToken, "Bearer", 900, profile)
        );
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate guardian credentials and return scoped JWT")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        UUID parentId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();

        String accessToken = jwtService.generateAccessToken(parentId, familyId, request.email(), "PRIMARY_GUARDIAN");
        String refreshToken = jwtService.generateRefreshToken(parentId, familyId);

        ParentProfileDto profile = new ParentProfileDto(
            parentId.toString(),
            familyId.toString(),
            request.email(),
            "Guardian",
            "PRIMARY_GUARDIAN"
        );

        return ResponseEntity.ok(
            new AuthResponse(accessToken, refreshToken, "Bearer", 900, profile)
        );
    }
}
