package com.feel.backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 비밀번호 검증 실패 횟수 제한.
 * 백엔드가 단일 인스턴스이므로 메모리에 보관한다 (재시작 시 초기화). 여러 대로 늘리면 공유 저장소로 옮길 것.
 */
@Service
public class LoginAttemptService {

    static final int ACCOUNT_IP_LIMIT = 5;
    static final int IP_LIMIT = 20;
    static final int ACCOUNT_LIMIT = 100;
    static final Duration SHORT_WINDOW = Duration.ofMinutes(15);
    static final Duration LONG_WINDOW = Duration.ofHours(1);
    static final int MAX_ENTRIES = 10_000;

    private record Rule(String key, int limit, Duration window) {}

    private static final class Counter {
        private int count;
        private final long expiresAt;

        private Counter(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    private final Clock clock;
    private final Map<String, Counter> counters = new LinkedHashMap<>();

    @Autowired
    public LoginAttemptService() {
        this(Clock.systemUTC());
    }

    LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    /**
     * 비밀번호 검증 전에 호출. 동시 요청으로 한도를 넘지 못하도록 먼저 실패로 집계하고, 성공하면 되돌린다.
     * 차단 중인 요청은 집계하지 않으므로 차단 시간이 늘어나지 않는다.
     */
    public synchronized void acquire(String accountKey, String clientIp) {
        long now = clock.millis();
        List<Rule> rules = rules(accountKey, clientIp);

        long blockedUntil = 0;
        for (Rule rule : rules) {
            Counter counter = activeCounter(rule.key(), now);
            if (counter != null && counter.count >= rule.limit()) {
                blockedUntil = Math.max(blockedUntil, counter.expiresAt);
            }
        }
        if (blockedUntil > 0) {
            throw new TooManyLoginAttemptsException((blockedUntil - now + 999) / 1000);
        }

        makeRoom(now, rules.size());
        for (Rule rule : rules) {
            counters.computeIfAbsent(rule.key(), k -> new Counter(now + rule.window().toMillis())).count++;
        }
    }

    /** 검증 성공: 해당 계정+IP 기록은 지우고, 나머지는 이번 시도분만 되돌린다. */
    public synchronized void recordSuccess(String accountKey, String clientIp) {
        counters.remove(accountIpKey(accountKey, clientIp));
        release(ipKey(clientIp));
        release(accountKey(accountKey));
    }

    private void release(String key) {
        Counter counter = counters.get(key);
        if (counter != null && --counter.count <= 0) {
            counters.remove(key);
        }
    }

    private Counter activeCounter(String key, long now) {
        Counter counter = counters.get(key);
        if (counter != null && counter.expiresAt <= now) {
            counters.remove(key);
            return null;
        }
        return counter;
    }

    private void makeRoom(long now, int needed) {
        if (counters.size() + needed <= MAX_ENTRIES) {
            return;
        }
        counters.values().removeIf(counter -> counter.expiresAt <= now);
        var oldest = counters.entrySet().iterator();
        while (counters.size() + needed > MAX_ENTRIES && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }

    synchronized int size() {
        return counters.size();
    }

    private static List<Rule> rules(String accountKey, String clientIp) {
        return List.of(
                new Rule(accountIpKey(accountKey, clientIp), ACCOUNT_IP_LIMIT, SHORT_WINDOW),
                new Rule(ipKey(clientIp), IP_LIMIT, SHORT_WINDOW),
                new Rule(accountKey(accountKey), ACCOUNT_LIMIT, LONG_WINDOW));
    }

    private static String accountIpKey(String accountKey, String clientIp) {
        return "account-ip|" + clientIp + "|" + accountKey;
    }

    private static String ipKey(String clientIp) {
        return "ip|" + clientIp;
    }

    private static String accountKey(String accountKey) {
        return "account|" + accountKey;
    }
}
