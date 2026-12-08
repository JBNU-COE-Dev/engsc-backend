package com.feel.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feel.backend.entity.AdminUser;
import com.feel.backend.repository.AdminUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authcontroller;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.google.client-id=test-client",
        "app.admin.username=",
        "app.admin.password=",
        "jwt.secret=test-secret-test-secret-test-secret-123",
        "jwt.expiration=86400000",
        "jwt.admin-expiration=7200000",
        "app.auth.trust-proxy-headers=true"
})
@AutoConfigureMockMvc
class AuthControllerTest {

    private static final String CURRENT = "current-password-1";
    private static final String NEW = "brand-new-password-2";
    private static final String NGINX = "172.18.0.5";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired AdminUserRepository adminUserRepository;
    @Autowired PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        adminUserRepository.deleteAll();
        adminUserRepository.save(AdminUser.builder()
                .username("admin").password(passwordEncoder.encode(CURRENT)).build());
    }

    private ResultActions login(String username, String password, String remoteAddr, String realIp) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(remoteAddr);
                    return request;
                })
                .header("X-Real-IP", realIp)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("username", username, "password", password))));
    }

    private ResultActions changePassword(String token, String current, String next) throws Exception {
        return mockMvc.perform(post("/api/auth/admin/password")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("currentPassword", current, "newPassword", next))));
    }

    private static String token(ObjectMapper mapper, ResultActions result) throws Exception {
        return mapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("token").asText();
    }

    @Test
    void sixthAttemptIsBlockedEvenWithCorrectPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("admin", "wrong", NGINX, "203.0.113.1").andExpect(status().isUnauthorized());
        }
        login("admin", CURRENT, NGINX, "203.0.113.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").isNotEmpty());
        login("admin", CURRENT, NGINX, "203.0.113.2").andExpect(status().isOk());
    }

    @Test
    void unknownAccountIsBlockedTheSameWay() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("nobody", "wrong", NGINX, "203.0.113.3").andExpect(status().isUnauthorized());
        }
        login("nobody", "wrong", NGINX, "203.0.113.3").andExpect(status().isTooManyRequests());
    }

    @Test
    void forgedRealIpFromOutsideIsIgnored() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("admin", "wrong", "198.51.100.9", "203.0.113.1" + i).andExpect(status().isUnauthorized());
        }
        login("admin", "wrong", "198.51.100.9", "203.0.113.99").andExpect(status().isTooManyRequests());
    }

    @Test
    void passwordChangeFlow() throws Exception {
        String oldToken = token(objectMapper, login("admin", CURRENT, NGINX, "203.0.113.4"));

        changePassword(oldToken, "wrong", NEW).andExpect(status().isBadRequest());
        changePassword(oldToken, CURRENT, "short").andExpect(status().isBadRequest());
        changePassword("invalid", CURRENT, NEW).andExpect(status().isUnauthorized());
        String newToken = token(objectMapper, changePassword(oldToken, CURRENT, NEW));

        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/verify").header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordAccount").value(true))
                .andExpect(jsonPath("$.mustChangePassword").value(false));
    }
}
