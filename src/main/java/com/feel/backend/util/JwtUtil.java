package com.feel.backend.util;

import com.feel.backend.auth.AuthRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Component
public class JwtUtil {

    public static final String ROLE_CLAIM = "role";
    public static final String VERSION_CLAIM = "ver";

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration:86400000}") // 기본 24시간
    private Long expiration;

    @Value("${jwt.admin-expiration:7200000}") // 관리자 기본 2시간
    private Long adminExpiration;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(String username, AuthRole role) {
        return generateToken(username, role, null);
    }

    /** @param tokenVersion admin_users 계정의 token_version. Google 로그인은 null */
    public String generateToken(String username, AuthRole role, Integer tokenVersion) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + (role == AuthRole.ADMIN ? adminExpiration : expiration));

        return Jwts.builder()
                .subject(username)
                .claim(ROLE_CLAIM, role.name())
                .claim(VERSION_CLAIM, tokenVersion)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(getSigningKey())
                .compact();
    }

    public String getUsernameFromToken(String token) {
        return parseClaims(token).getSubject();
    }

    public AuthRole getRoleFromToken(String token) {
        Object roleClaim = parseClaims(token).get(ROLE_CLAIM);
        return AuthRole.fromClaim(roleClaim != null ? roleClaim.toString() : null);
    }

    /** 버전이 없는 토큰(Google 로그인, 버전 도입 전 발급분)은 null */
    public Integer getVersionFromToken(String token) {
        return parseClaims(token).get(VERSION_CLAIM, Integer.class);
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
