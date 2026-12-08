package com.feel.backend.service;

import com.feel.backend.auth.AuthRole;
import com.feel.backend.dto.LoginResponse;
import com.feel.backend.entity.AdminUser;
import com.feel.backend.entity.User;
import com.feel.backend.repository.AdminUserRepository;
import com.feel.backend.repository.UserRepository;
import com.feel.backend.service.GoogleTokenVerifier.GoogleTokenInfo;
import com.feel.backend.util.JwtUtil;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private static final DateTimeFormatter SUSPENDED_UNTIL_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final int PASSWORD_MIN_LENGTH = 15;
    private static final int PASSWORD_MAX_BYTES = 72; // BCrypt는 72바이트까지만 사용
    private static final int PASSWORD_MIN_DISTINCT_CHARS = 5;
    private static final int USERNAME_MAX_LENGTH = 50; // admin_users.username
    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "123456789012345", "1234567890123456", "passwordpassword", "password12345678", "password123456789",
            "adminadminadmin", "admin1234567890", "administrator123", "qwertyuiopasdfgh", "qwertyuiop12345",
            "1q2w3e4r5t6y7u8i", "1qaz2wsx3edc4rfv");

    private final AdminUserRepository adminUserRepository;
    private final UserRepository userRepository;
    private final GoogleTokenVerifier googleTokenVerifier;
    private final JwtUtil jwtUtil;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttemptService;

    /** 없는 계정도 같은 시간이 걸리도록 비교하는 해시 */
    private String dummyPasswordHash;

    @PostConstruct
    void initDummyPasswordHash() {
        dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public LoginResponse login(String username, String password, String clientIp) {
        AdminUser user = adminUserRepository.findByUsername(username).orElse(null);
        String attemptKey = user != null ? attemptKey(user) : unknownAttemptKey(username);
        loginAttemptService.acquire(attemptKey, clientIp);

        boolean passwordMatches = passwordEncoder.matches(
                password, user != null ? user.getPassword() : dummyPasswordHash);
        if (user == null || !passwordMatches) {
            throw new RuntimeException("사용자명 또는 비밀번호가 올바르지 않습니다.");
        }
        loginAttemptService.recordSuccess(attemptKey, clientIp);

        return issueAdminUserToken(user);
    }

    /**
     * 관리자 비밀번호 변경. token_version을 올려 기존 토큰을 모두 무효화하고 새 토큰을 발급한다.
     * 잘못된 요청은 IllegalArgumentException.
     */
    @Transactional
    public LoginResponse changeAdminPassword(String username, String currentPassword, String newPassword, String clientIp) {
        AdminUser user = adminUserRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("비밀번호로 로그인하는 관리자 계정이 아닙니다."));

        String attemptKey = attemptKey(user);
        loginAttemptService.acquire(attemptKey, clientIp);
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("현재 비밀번호가 올바르지 않습니다.");
        }
        loginAttemptService.recordSuccess(attemptKey, clientIp);

        assertPasswordAllowed(currentPassword, newPassword);
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        user.setMustChangePassword(false);
        return issueAdminUserToken(user);
    }

    private LoginResponse issueAdminUserToken(AdminUser user) {
        return LoginResponse.builder()
                .token(jwtUtil.generateToken(user.getUsername(), AuthRole.ADMIN, user.getTokenVersion()))
                .username(user.getUsername())
                .build();
    }

    /** MySQL은 대소문자 등을 구분하지 않고 조회하므로, 입력값이 아닌 계정 ID로 집계해야 우회할 수 없다. */
    private static String attemptKey(AdminUser user) {
        return "id:" + user.getId();
    }

    private static String unknownAttemptKey(String username) {
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        return "name:" + normalized.substring(0, Math.min(normalized.length(), USERNAME_MAX_LENGTH));
    }

    private static void assertPasswordAllowed(String currentPassword, String newPassword) {
        if (newPassword.codePointCount(0, newPassword.length()) < PASSWORD_MIN_LENGTH) {
            throw new IllegalArgumentException("새 비밀번호는 " + PASSWORD_MIN_LENGTH + "자 이상이어야 합니다.");
        }
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new IllegalArgumentException(
                    "새 비밀번호가 너무 깁니다. (영문 " + PASSWORD_MAX_BYTES + "자, 한글 " + PASSWORD_MAX_BYTES / 3 + "자 이하)");
        }
        if (newPassword.equals(currentPassword)) {
            throw new IllegalArgumentException("현재 비밀번호와 다른 비밀번호를 입력해주세요.");
        }
        if (COMMON_PASSWORDS.contains(newPassword.toLowerCase(Locale.ROOT))
                || newPassword.codePoints().distinct().count() < PASSWORD_MIN_DISTINCT_CHARS) {
            throw new IllegalArgumentException("추측하기 쉬운 비밀번호는 사용할 수 없습니다.");
        }
    }

    public boolean validateToken(String token) {
        return jwtUtil.validateToken(token);
    }

    public String getUsernameFromToken(String token) {
        return jwtUtil.getUsernameFromToken(token);
    }

    /**
     * 토큰 검증 후 사용자 정보 반환 (username=email, nickname, role, id)
     * id는 USER일 때만 users PK. ADMIN은 null.
     */
    public record VerifyUserInfo(String username, String nickname, AuthRole role, Long id,
                                 boolean passwordAccount, boolean mustChangePassword) {}

    public VerifyUserInfo verifyAndGetUserInfo(String token) {
        if (!validateToken(token)) {
            throw new RuntimeException("유효하지 않은 토큰입니다.");
        }
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role == null) {
            throw new RuntimeException("유효하지 않은 토큰입니다. 다시 로그인해주세요.");
        }
        String username = getUsernameFromToken(token);
        Optional<AdminUser> adminUser = assertAccountUsable(token, role);
        if (role == AuthRole.USER) {
            User user = userRepository.findByEmail(username)
                    .orElseThrow(() -> new RuntimeException("회원 정보를 찾을 수 없습니다."));
            return new VerifyUserInfo(username, user.getNickname(), role, user.getId(), false, false);
        }
        return new VerifyUserInfo(username, null, role, null,
                adminUser.isPresent(), adminUser.map(AdminUser::isMustChangePassword).orElse(false));
    }

    public void logout(String token) {
        // JWT는 stateless이므로 서버 측에서 별도 처리 불필요
        // 필요시 토큰 블랙리스트를 구현할 수 있음
    }

    /**
     * Authorization 헤더 검증 후 ADMIN 전용. 기존 쓰기 API용.
     */
    public String validateAuthHeader(String authHeader) {
        return requireAdmin(authHeader);
    }

    /** 비밀번호 변경 전용. 변경이 필요한 계정도 허용하며 토큰 subject를 반환한다. */
    public String requireAdminForPasswordChange(String authHeader) {
        String token = extractAndValidateToken(authHeader, true);
        if (jwtUtil.getRoleFromToken(token) != AuthRole.ADMIN) {
            throw new RuntimeException("관리자 권한이 필요합니다.");
        }
        return getUsernameFromToken(token);
    }

    public String requireAdmin(String authHeader) {
        String token = extractAndValidateToken(authHeader);
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role != AuthRole.ADMIN) {
            throw new RuntimeException("관리자 권한이 필요합니다.");
        }
        return token;
    }

    /**
     * 로그인 회원(USER) 또는 관리자(ADMIN) 허용.
     */
    public String requireUser(String authHeader) {
        String token = extractAndValidateToken(authHeader);
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role != AuthRole.USER && role != AuthRole.ADMIN) {
            throw new RuntimeException("로그인이 필요합니다.");
        }
        return token;
    }

    public AuthRole getRole(String authHeader) {
        String token = extractAndValidateToken(authHeader);
        return jwtUtil.getRoleFromToken(token);
    }

    /**
     * Authorization 헤더에서 현재 일반 회원(User)을 조회.
     * ADMIN 토큰이면 users 테이블에 없으므로 예외.
     */
    public User resolveCurrentUser(String authHeader) {
        String token = requireUser(authHeader);
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role != AuthRole.USER) {
            throw new RuntimeException("일반 회원만 사용할 수 있습니다.");
        }
        String email = getUsernameFromToken(token);
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("회원 정보를 찾을 수 없습니다."));
    }

    /**
     * USER면 User 엔티티, ADMIN이면 null.
     */
    public User resolveCurrentUserOrNullForAdmin(String authHeader) {
        String token = requireUser(authHeader);
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role == AuthRole.ADMIN) {
            return null;
        }
        String email = getUsernameFromToken(token);
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("회원 정보를 찾을 수 없습니다."));
    }

    private String extractAndValidateToken(String authHeader) {
        return extractAndValidateToken(authHeader, false);
    }

    private String extractAndValidateToken(String authHeader, boolean allowPendingPasswordChange) {
        if (authHeader == null || authHeader.isBlank()) {
            throw new RuntimeException("인증 토큰이 필요합니다.");
        }
        if (!authHeader.startsWith("Bearer ")) {
            throw new RuntimeException("유효하지 않은 토큰 형식입니다.");
        }
        String token = authHeader.substring(7);
        if (!validateToken(token)) {
            throw new RuntimeException("유효하지 않은 토큰입니다.");
        }
        AuthRole role = jwtUtil.getRoleFromToken(token);
        if (role == null) {
            throw new RuntimeException("유효하지 않은 토큰입니다. 다시 로그인해주세요.");
        }
        boolean pendingPasswordChange = assertAccountUsable(token, role)
                .map(AdminUser::isMustChangePassword)
                .orElse(false);
        if (pendingPasswordChange && !allowPendingPasswordChange) {
            throw new RuntimeException("비밀번호를 변경한 후 이용해주세요.");
        }
        return token;
    }

    /**
     * JWT는 만료 전까지 유효하므로, 정지·권한 해제·비밀번호 변경이 즉시 반영되도록 요청마다 DB 상태를 확인한다.
     * - ADMIN: 토큰 버전이 일치하는 admin_users 계정이거나, 관리자 권한(role=ADMIN)을 가진 정상 회원
     * - USER: 정지되지 않은 회원
     *
     * @return admin_users 계정의 토큰이면 해당 계정, 아니면 empty
     */
    private Optional<AdminUser> assertAccountUsable(String token, AuthRole role) {
        String subject = getUsernameFromToken(token);
        if (role == AuthRole.ADMIN) {
            Optional<AdminUser> adminUser = adminUserRepository.findByUsername(subject);
            if (adminUser.isPresent()) {
                Integer tokenVersion = jwtUtil.getVersionFromToken(token);
                if (tokenVersion == null || tokenVersion != adminUser.get().getTokenVersion()) {
                    throw new RuntimeException("로그인이 만료되었습니다. 다시 로그인해주세요.");
                }
                return adminUser;
            }
            User user = userRepository.findByEmail(subject)
                    .orElseThrow(() -> new RuntimeException("관리자 계정을 찾을 수 없습니다. 다시 로그인해주세요."));
            assertNotSuspended(user);
            if (!user.isAdmin()) {
                throw new RuntimeException("관리자 권한이 없는 계정입니다.");
            }
            return Optional.empty();
        }
        User user = userRepository.findByEmail(subject)
                .orElseThrow(() -> new RuntimeException("회원 정보를 찾을 수 없습니다."));
        assertNotSuspended(user);
        return Optional.empty();
    }

    private void assertNotSuspended(User user) {
        if (!user.isSuspended()) {
            return;
        }
        String period = user.getSuspendedUntil() == null
                ? "영구 정지"
                : user.getSuspendedUntil().format(SUSPENDED_UNTIL_FORMAT) + "까지";
        throw new RuntimeException("이용이 정지된 계정입니다. (" + period + ", 사유: " + user.getSuspendReason() + ")");
    }

    /**
     * 관리자 페이지 Google 로그인. 관리자 권한(role=ADMIN)을 가진 정상 회원만 ADMIN 토큰 발급.
     */
    public LoginResponse adminGoogleLogin(String idToken) {
        GoogleTokenInfo info = googleTokenVerifier.verify(idToken);
        String email = info.getEmail();
        if (email == null || email.isBlank() || !GoogleTokenVerifier.isAllowedEmail(email)) {
            throw new RuntimeException("전북대학교 웹메일(@jbnu.ac.kr)로만 로그인할 수 있습니다.");
        }
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("관리자 권한이 없는 계정입니다."));
        assertNotSuspended(user);
        if (!user.isAdmin()) {
            throw new RuntimeException("관리자 권한이 없는 계정입니다.");
        }
        return LoginResponse.builder()
                .token(jwtUtil.generateToken(email, AuthRole.ADMIN))
                .username(email)
                .nickname(user.getNickname())
                .build();
    }

    /**
     * Google ID 토큰으로 로그인 (@jbnu.ac.kr 도메인만 허용)
     * - 기존 사용자: JWT 발급
     * - 신규 사용자: needSignup=true 반환 (닉네임 입력 후 signup 호출)
     */
    public LoginResponse googleLogin(String idToken) {
        GoogleTokenInfo info = googleTokenVerifier.verify(idToken);
        String email = info.getEmail();
        if (email == null || email.isBlank()) {
            throw new RuntimeException("이메일 정보를 가져올 수 없습니다.");
        }
        if (!GoogleTokenVerifier.isAllowedEmail(email)) {
            throw new RuntimeException("전북대학교 웹메일(@jbnu.ac.kr)로만 로그인할 수 있습니다.");
        }

        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null) {
            return LoginResponse.builder()
                    .needSignup(true)
                    .email(email)
                    .build();
        }
        assertNotSuspended(user);
        return LoginResponse.builder()
                .id(user.getId())
                .token(jwtUtil.generateToken(email, AuthRole.USER))
                .username(email)
                .nickname(user.getNickname())
                .needSignup(false)
                .build();
    }

    /**
     * 회원가입 완료 (닉네임 저장 후 JWT 발급)
     */
    @Transactional
    public LoginResponse completeSignup(String idToken, String nickname) {
        GoogleTokenInfo info = googleTokenVerifier.verify(idToken);
        String email = info.getEmail();
        if (email == null || email.isBlank()) {
            throw new RuntimeException("이메일 정보를 가져올 수 없습니다.");
        }
        if (!GoogleTokenVerifier.isAllowedEmail(email)) {
            throw new RuntimeException("전북대학교 웹메일(@jbnu.ac.kr)로만 가입할 수 있습니다.");
        }
        if (userRepository.existsByEmail(email)) {
            throw new RuntimeException("이미 가입된 이메일입니다.");
        }
        if (userRepository.existsByNickname(nickname)) {
            throw new RuntimeException("이미 사용 중인 닉네임입니다.");
        }

        User user = User.builder()
                .email(email)
                .nickname(nickname.trim())
                .build();
        userRepository.save(user);

        String token = jwtUtil.generateToken(email, AuthRole.USER);
        return LoginResponse.builder()
                .id(user.getId())
                .token(token)
                .username(email)
                .nickname(user.getNickname())
                .needSignup(false)
                .build();
    }
}
