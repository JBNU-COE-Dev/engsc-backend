package com.feel.backend.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.ColumnDefault;

@Entity
@Table(name = "admin_users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 50)
    private String username;

    @Column(nullable = false)
    private String password; // BCrypt로 해싱된 비밀번호

    /** JWT의 ver 클레임과 비교. 값을 올리면 이전에 발급된 토큰이 모두 무효화된다. */
    @ColumnDefault("0")
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    /** true면 비밀번호를 변경하기 전까지 다른 API를 사용할 수 없다. */
    @ColumnDefault("false")
    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;
}
