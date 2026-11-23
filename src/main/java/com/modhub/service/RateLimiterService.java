package com.modhub.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ユーザーごとの投稿レートリミット (インメモリ)。
 * 既定では 1ユーザーあたり 1時間に10件まで。
 * 連続投稿や同一ファイルの重複保存の抑止 (要件定義書 3.2) を目的とする。
 */
@Service
public class RateLimiterService {

    private final int maxPerHour;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public RateLimiterService(@Value("${app.upload.rate-limit-per-hour:10}") int maxPerHour) {
        this.maxPerHour = maxPerHour;
    }

    /**
     * 投稿を許可する場合は true を返し、試行を記録する。
     * 上限を超えている場合は false を返し、記録しない。
     */
    public synchronized boolean tryAcquire(String username) {
        Deque<Instant> times = attempts.computeIfAbsent(username, k -> new ArrayDeque<>());
        Instant oneHourAgo = Instant.now().minusSeconds(3600);
        while (!times.isEmpty() && times.peekFirst().isBefore(oneHourAgo)) {
            times.pollFirst();
        }
        if (times.size() >= maxPerHour) {
            return false;
        }
        times.addLast(Instant.now());
        return true;
    }
}
