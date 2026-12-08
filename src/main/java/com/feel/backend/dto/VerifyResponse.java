package com.feel.backend.dto;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VerifyResponse {
    private boolean valid;
    /** users 테이블 PK (일반 회원). ADMIN은 null */
    private Long id;
    private String username; // 이메일
    private String nickname; // users 테이블 닉네임 (있으면)
    /** ADMIN | USER */
    private String role;
    /** 아이디/비밀번호 관리자 계정 여부 (비밀번호 변경 가능) */
    private boolean passwordAccount;
    /** 비밀번호를 변경해야 다른 API를 사용할 수 있는 상태 */
    private boolean mustChangePassword;
}
