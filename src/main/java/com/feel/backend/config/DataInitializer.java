package com.feel.backend.config;

import com.feel.backend.entity.AdminUser;
import com.feel.backend.repository.AdminUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final AdminUserRepository adminUserRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.admin.username:}")
    private String adminUsername;

    @Value("${app.admin.password:}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        if (!StringUtils.hasText(adminUsername) || !StringUtils.hasText(adminPassword)) {
            log.info("Admin seed skipped: app.admin.username/password is not set");
            return;
        }

        // 환경변수는 최초 계정 생성에만 사용한다. ADMIN_USERNAME을 바꿔도 관리자가 추가되지 않는다.
        if (adminUserRepository.count() > 0) {
            log.info("Admin seed skipped: admin account already exists");
            return;
        }

        adminUserRepository.save(AdminUser.builder()
                .username(adminUsername)
                .password(passwordEncoder.encode(adminPassword))
                .mustChangePassword(true)
                .build());

        log.info("Admin account created: {}", adminUsername);
    }
}
