package com.feel.backend.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptServiceTest {

    private static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final LoginAttemptService service = new LoginAttemptService(clock);

    private void fail(String account, String ip, int times) {
        for (int i = 0; i < times; i++) {
            service.acquire(account, ip);
        }
    }

    private void assertBlocked(String account, String ip) {
        assertThatThrownBy(() -> service.acquire(account, ip)).isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void blocksSameAccountAndIpUntilWindowEnds() {
        fail("a", "1.1.1.1", LoginAttemptService.ACCOUNT_IP_LIMIT);
        assertBlocked("a", "1.1.1.1");

        // 다른 IP의 정상 관리자는 로그인할 수 있다
        assertThatCode(() -> service.acquire("a", "2.2.2.2")).doesNotThrowAnyException();

        // 차단 중 재시도해도 차단 시간이 늘어나지 않는다
        clock.advance(LoginAttemptService.SHORT_WINDOW.minusSeconds(1));
        assertBlocked("a", "1.1.1.1");
        clock.advance(Duration.ofSeconds(1));
        assertThatCode(() -> service.acquire("a", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void blocksIpTryingManyAccounts() {
        for (int i = 0; i < LoginAttemptService.IP_LIMIT; i++) {
            service.acquire("account" + i, "1.1.1.1");
        }
        assertBlocked("another", "1.1.1.1");
    }

    @Test
    void blocksAccountAttackedFromManyIps() {
        for (int i = 0; i < LoginAttemptService.ACCOUNT_LIMIT; i++) {
            service.acquire("a", "10.0.0." + i);
        }
        assertBlocked("a", "10.0.1.1");
    }

    @Test
    void successClearsFailuresAndIsNotCounted() {
        for (int i = 0; i < LoginAttemptService.ACCOUNT_LIMIT + 1; i++) {
            service.acquire("a", "1.1.1.1");
            service.recordSuccess("a", "1.1.1.1");
        }
        assertThat(service.size()).isZero();
    }

    @Test
    void concurrentRequestsCannotExceedLimit() throws Exception {
        AtomicInteger allowed = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(16);
        var tasks = java.util.Collections.nCopies(200, (java.util.concurrent.Callable<Void>) () -> {
            try {
                service.acquire("a", "1.1.1.1");
                allowed.incrementAndGet();
            } catch (TooManyLoginAttemptsException ignored) {
                // 차단됨
            }
            return null;
        });
        pool.invokeAll(tasks);
        pool.shutdown();
        assertThat(allowed).hasValue(LoginAttemptService.ACCOUNT_IP_LIMIT);
    }

    @Test
    void memoryIsBounded() {
        for (int i = 0; i < LoginAttemptService.MAX_ENTRIES; i++) {
            service.acquire("account" + i, "ip" + i);
        }
        assertThat(service.size()).isLessThanOrEqualTo(LoginAttemptService.MAX_ENTRIES);
    }
}
