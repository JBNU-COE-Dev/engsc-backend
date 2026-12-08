package com.feel.backend.service;

import com.feel.backend.auth.AuthRole;
import com.feel.backend.config.DataInitializer;
import com.feel.backend.entity.AdminUser;
import com.feel.backend.entity.User;
import com.feel.backend.entity.UserRole;
import com.feel.backend.repository.AdminUserRepository;
import com.feel.backend.repository.UserRepository;
import com.feel.backend.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authservice;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.google.client-id=test-client",
        "app.admin.username=",
        "app.admin.password=",
        "jwt.secret=test-secret-test-secret-test-secret-123",
        "jwt.expiration=86400000",
        "jwt.admin-expiration=7200000",
        "app.auth.trust-proxy-headers=true"
})
class AuthServiceTest {

    private static final String CURRENT = "current-password-1";
    private static final String NEW = "brand-new-password-2";

    @Autowired AuthService authService;
    @Autowired AdminUserRepository adminUserRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtUtil jwtUtil;

    /** 테스트마다 다른 IP를 써서 시도 횟수가 섞이지 않게 한다 */
    private final String ip = UUID.randomUUID().toString();

    @BeforeEach
    void setUp() {
        adminUserRepository.deleteAll();
        userRepository.deleteAll();
    }

    private void saveAdmin(boolean mustChangePassword) {
        adminUserRepository.save(AdminUser.builder()
                .username("admin")
                .password(passwordEncoder.encode(CURRENT))
                .mustChangePassword(mustChangePassword)
                .build());
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void changingPasswordInvalidatesOldTokensAndPassword() {
        saveAdmin(false);
        String oldToken = authService.login("admin", CURRENT, ip).getToken();
        authService.requireAdmin(bearer(oldToken));

        String newToken = authService.changeAdminPassword("admin", CURRENT, NEW, ip).getToken();

        assertThatThrownBy(() -> authService.requireAdmin(bearer(oldToken))).hasMessageContaining("다시 로그인");
        assertThatThrownBy(() -> authService.verifyAndGetUserInfo(oldToken)).hasMessageContaining("다시 로그인");
        assertThatCode(() -> authService.requireAdmin(bearer(newToken))).doesNotThrowAnyException();
        assertThatThrownBy(() -> authService.login("admin", CURRENT, ip)).isInstanceOf(RuntimeException.class);
        assertThatCode(() -> authService.login("admin", NEW, ip)).doesNotThrowAnyException();
    }

    @Test
    void tokenWithoutVersionIsRejectedForPasswordAccount() {
        saveAdmin(false);
        String legacyToken = jwtUtil.generateToken("admin", AuthRole.ADMIN);
        assertThatThrownBy(() -> authService.requireAdmin(bearer(legacyToken))).hasMessageContaining("다시 로그인");
    }

    @Test
    void pendingPasswordChangeBlocksEverythingElse() {
        saveAdmin(true);
        String token = authService.login("admin", CURRENT, ip).getToken();

        assertThatThrownBy(() -> authService.requireAdmin(bearer(token))).hasMessageContaining("비밀번호를 변경");
        assertThatThrownBy(() -> authService.requireUser(bearer(token))).hasMessageContaining("비밀번호를 변경");
        assertThat(authService.verifyAndGetUserInfo(token).mustChangePassword()).isTrue();
        assertThat(authService.requireAdminForPasswordChange(bearer(token))).isEqualTo("admin");

        String newToken = authService.changeAdminPassword("admin", CURRENT, NEW, ip).getToken();
        assertThatCode(() -> authService.requireAdmin(bearer(newToken))).doesNotThrowAnyException();
        assertThat(authService.verifyAndGetUserInfo(newToken).mustChangePassword()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "short-pass-14c",                   // 15자 미만
            CURRENT,                            // 기존과 동일
            "PasswordPassword",                 // 흔한 값
            "aaaaaaaaaaaaaaaaaaaa",             // 반복
            "가나다라마바사아자차카타파하거너더러머버서어저처커" // 25자, 75바이트
    })
    void rejectsWeakPasswords(String candidate) {
        saveAdmin(false);
        assertThatThrownBy(() -> authService.changeAdminPassword("admin", CURRENT, candidate, ip))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> authService.login("admin", CURRENT, ip)).doesNotThrowAnyException();
    }

    @Test
    void googleAdminIsUnaffectedByTokenVersionAndHasNoPassword() {
        userRepository.save(User.builder().email("a@jbnu.ac.kr").nickname("a").role(UserRole.ADMIN).build());
        String token = jwtUtil.generateToken("a@jbnu.ac.kr", AuthRole.ADMIN);

        assertThatCode(() -> authService.requireAdmin(bearer(token))).doesNotThrowAnyException();
        assertThat(authService.verifyAndGetUserInfo(token).passwordAccount()).isFalse();
        assertThatThrownBy(() -> authService.changeAdminPassword("a@jbnu.ac.kr", CURRENT, NEW, ip))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void adminTokensExpireSoonerThanUserTokens() {
        assertThat(lifetime(jwtUtil.generateToken("a", AuthRole.ADMIN))).isEqualTo(7_200_000L);
        assertThat(lifetime(jwtUtil.generateToken("a", AuthRole.USER))).isEqualTo(86_400_000L);
    }

    private static long lifetime(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(
                        "test-secret-test-secret-test-secret-123".getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        return claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
    }

    @Test
    void seedRunsOnlyWhenNoAdminExistsAndRequiresPasswordChange() {
        seed("first", "initial-password");
        seed("second", "other-password");

        assertThat(adminUserRepository.findAll()).singleElement().satisfies(admin -> {
            assertThat(admin.getUsername()).isEqualTo("first");
            assertThat(admin.isMustChangePassword()).isTrue();
        });
    }

    private void seed(String username, String password) {
        DataInitializer initializer = new DataInitializer(adminUserRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "adminUsername", username);
        ReflectionTestUtils.setField(initializer, "adminPassword", password);
        initializer.run();
    }
}
