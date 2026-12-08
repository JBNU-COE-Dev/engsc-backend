package com.feel.backend.service;

import lombok.Getter;

/** 로그인 시도 한도 초과. 컨트롤러에서 401과 구분해 429로 응답하기 위한 예외. */
@Getter
public class TooManyLoginAttemptsException extends RuntimeException {

    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(long retryAfterSeconds) {
        super("로그인 시도가 너무 많습니다. 약 " + Math.max(1, (retryAfterSeconds + 59) / 60) + "분 후 다시 시도해주세요.");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
