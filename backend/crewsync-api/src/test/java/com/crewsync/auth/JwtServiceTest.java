package com.crewsync.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-must-be-at-least-32-bytes-long!!";

    private SecurityProperties securityProperties() {
        return new SecurityProperties(
                new SecurityProperties.Jwt(SECRET, 15, "crewsync"),
                new SecurityProperties.RefreshCookie("crewsync_refresh", 7, false, "Lax", "/api/v1/auth"),
                List.of(),
                new SecurityProperties.RateLimit(10)
        );
    }

    @Test
    void issuesValidHs256JwtAcceptedByProductionJwtDecoder() {
        SecurityConfig config = new SecurityConfig();
        SecurityProperties props = securityProperties();
        SecretKey key = config.jwtSecretKey(props);
        JwtEncoder encoder = config.jwtEncoder(key);
        JwtDecoder decoder = config.jwtDecoder(key, props);
        Clock clock = Clock.systemUTC();
        JwtService service = new JwtService(encoder, props, clock);

        UUID userId = UUID.randomUUID();
        UUID empId = UUID.randomUUID();
        User user = new User(userId, empId, "rohan@crewsync.local", "h", "Rohan K.", Role.EMPLOYEE, true, Instant.now(clock));

        String token = service.issueAccessToken(user);
        Jwt decoded = decoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo(userId.toString());
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("crewsync");
        assertThat(decoded.getClaimAsString("email")).isEqualTo("rohan@crewsync.local");
        assertThat(decoded.getClaimAsString("role")).isEqualTo("EMPLOYEE");
        assertThat(decoded.getClaimAsString("employeeId")).isEqualTo(empId.toString());
        assertThat(decoded.getExpiresAt()).isAfter(decoded.getIssuedAt());
    }

    @Test
    void productionJwtDecoderRejectsValidlySignedTokenWithWrongIssuer() {
        SecurityConfig config = new SecurityConfig();
        SecurityProperties props = securityProperties();
        SecretKey key = config.jwtSecretKey(props);
        JwtDecoder decoder = config.jwtDecoder(key, props);
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));

        Instant now = Instant.now();
        JwtClaimsSet forgedIssuerClaims = JwtClaimsSet.builder()
                .issuer("wrong-issuer")
                .issuedAt(now)
                .expiresAt(now.plus(15, ChronoUnit.MINUTES))
                .subject(UUID.randomUUID().toString())
                .claim("role", "MANAGER")
                .build();
        String forgedToken = encoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), forgedIssuerClaims)
        ).getTokenValue();

        assertThatThrownBy(() -> decoder.decode(forgedToken))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("iss");
    }
}
