package com.familyguard.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tenant Boundary Security Filter (STRIDE: Info Disclosure / BOLA Prevention)
 * Verifies that the family_id claimed in URL paths matches the authenticated token's family_id.
 */
@Component
public class TenantSecurityFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private static final Pattern FAMILY_PATH_PATTERN = Pattern.compile("^/v1/families/([a-fA-F0-9\\-]+)(/.*)?$");

    public TenantSecurityFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            try {
                Claims claims = jwtService.validateAndExtractClaims(token);
                String parentId = claims.getSubject();
                String tokenFamilyId = claims.get("family_id", String.class);
                String role = claims.get("role", String.class);

                // Check tenant boundary if path targets a specific family
                String requestUri = request.getRequestURI();
                Matcher matcher = FAMILY_PATH_PATTERN.matcher(requestUri);
                if (matcher.matches()) {
                    String pathFamilyId = matcher.group(1);
                    if (!pathFamilyId.equalsIgnoreCase(tokenFamilyId)) {
                        // Strict RFC 7807 Tenant Isolation Violation
                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                        response.setContentType("application/problem+json");
                        response.getWriter().write(
                            "{\"type\":\"https://api.familyguard.internal/errors/CROSS_TENANT_FORBIDDEN\"," +
                            "\"title\":\"Cross-Tenant Access Prohibited\"," +
                            "\"status\":403," +
                            "\"detail\":\"Authenticated guardian does not have access to family ID: " + pathFamilyId + "\"," +
                            "\"instance\":\"" + requestUri + "\"}"
                        );
                        return;
                    }
                }

                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    parentId,
                    tokenFamilyId,
                    List.of(new SimpleGrantedAuthority("ROLE_" + (role != null ? role : "PRIMARY_GUARDIAN")))
                );

                SecurityContextHolder.getContext().setAuthentication(authentication);

            } catch (Exception e) {
                SecurityContextHolder.clearContext();
                // Expired or invalid token
            }
        }

        filterChain.doFilter(request, response);
    }
}
