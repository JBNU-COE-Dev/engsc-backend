package com.feel.backend.controller;

import com.feel.backend.dto.ChangePasswordRequest;
import com.feel.backend.dto.ErrorResponse;
import com.feel.backend.dto.GoogleLoginRequest;
import com.feel.backend.dto.LoginRequest;
import com.feel.backend.dto.SignupRequest;
import com.feel.backend.dto.LoginResponse;
import com.feel.backend.dto.VerifyResponse;
import com.feel.backend.service.AuthService;
import com.feel.backend.service.TooManyLoginAttemptsException;
import com.feel.backend.util.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/google")
    public ResponseEntity<?> googleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        try {
            LoginResponse response = authService.googleLogin(request.getIdToken());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message(e.getMessage())
                    .build();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
        }
    }

    /** 관리자 페이지 Google 로그인 (관리자 권한을 받은 회원만) */
    @PostMapping("/admin/google")
    public ResponseEntity<?> adminGoogleLogin(@Valid @RequestBody GoogleLoginRequest request) {
        try {
            LoginResponse response = authService.adminGoogleLogin(request.getIdToken());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message(e.getMessage())
                    .build();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
        }
    }

    @PostMapping("/signup")
    public ResponseEntity<?> signup(@Valid @RequestBody SignupRequest request) {
        try {
            LoginResponse response = authService.completeSignup(request.getIdToken(), request.getNickname());
            return ResponseEntity.ok(response);
        } catch (RuntimeException e) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message(e.getMessage())
                    .build();
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        try {
            LoginResponse response = authService.login(
                    request.getUsername(), request.getPassword(), clientIpResolver.resolve(httpRequest));
            return ResponseEntity.ok(response);
        } catch (TooManyLoginAttemptsException e) {
            return tooManyAttempts(e);
        } catch (RuntimeException e) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message(e.getMessage())
                    .build();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
        }
    }

    /** 관리자 비밀번호 변경. 기존 토큰은 모두 무효화되고 새 토큰을 반환한다. */
    @PostMapping("/admin/password")
    public ResponseEntity<?> changeAdminPassword(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        String username;
        try {
            username = authService.requireAdminForPasswordChange(authHeader);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ErrorResponse.builder().message(e.getMessage()).build());
        }
        try {
            return ResponseEntity.ok(authService.changeAdminPassword(
                    username, request.getCurrentPassword(), request.getNewPassword(),
                    clientIpResolver.resolve(httpRequest)));
        } catch (TooManyLoginAttemptsException e) {
            return tooManyAttempts(e);
        } catch (IllegalArgumentException e) {
            // 현재 비밀번호 불일치도 400. 401이면 프론트가 세션 만료로 보고 로그아웃한다.
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ErrorResponse.builder().message(e.getMessage()).build());
        }
    }

    private ResponseEntity<ErrorResponse> tooManyAttempts(TooManyLoginAttemptsException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(e.getRetryAfterSeconds()))
                .body(ErrorResponse.builder().message(e.getMessage()).build());
    }

    @GetMapping("/verify")
    public ResponseEntity<?> verify(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message("유효하지 않은 토큰입니다.")
                    .build();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
        }

        String token = authHeader.substring(7); // "Bearer " 제거

        try {
            if (authService.validateToken(token)) {
                var verifyResult = authService.verifyAndGetUserInfo(token);
                VerifyResponse response = VerifyResponse.builder()
                        .valid(true)
                        .id(verifyResult.id())
                        .username(verifyResult.username())
                        .nickname(verifyResult.nickname())
                        .role(verifyResult.role().name())
                        .passwordAccount(verifyResult.passwordAccount())
                        .mustChangePassword(verifyResult.mustChangePassword())
                        .build();
                return ResponseEntity.ok(response);
            } else {
                ErrorResponse errorResponse = ErrorResponse.builder()
                        .message("유효하지 않은 토큰입니다.")
                        .build();
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
            }
        } catch (Exception e) {
            ErrorResponse errorResponse = ErrorResponse.builder()
                    .message("유효하지 않은 토큰입니다.")
                    .build();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorResponse);
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            authService.logout(token);
        }

        return ResponseEntity.ok(ErrorResponse.builder()
                .message("로그아웃되었습니다.")
                .build());
    }
}
