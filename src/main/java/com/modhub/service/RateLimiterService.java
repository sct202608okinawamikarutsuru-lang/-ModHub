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
 *
 * <p>方式はスライディングウィンドウ: ユーザーごとに「許可した投稿時刻」の
 * キューを持ち、判定のたびに直近1時間を過ぎた古い時刻を取り除いてから
 * 件数を数える。固定ウィンドウ (毎時0分にリセット等) と違い、
 * 境界付近で短時間に上限の2倍を投稿できる抜け道がない。</p>
 *
 * <p>状態はメモリ上のみに保持するため、アプリ再起動でリセットされ、
 * 複数インスタンス構成ではインスタンスごとに別々に数える。
 * 厳密な全体制限が必要になった場合は DB / Redis 等への移行が必要。</p>
 */
@Service
public class RateLimiterService {

    private final int maxPerHour;
    private Instant lastSweep = Instant.EPOCH;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public RateLimiterService(@Value("${app.upload.rate-limit-per-hour:10}") int maxPerHour) {
        this.maxPerHour = maxPerHour;
    }

    /**
     * 投稿を許可する場合は true を返し、試行を記録する。
     * 上限を超えている場合は false を返し、記録しない。
     *
     * <p>却下した試行を記録しないのは、制限中の連打によって
     * ウィンドウが後ろへずれ続け、回復が遅れるのを防ぐため。</p>
     *
     * <p>{@code synchronized} は、キューが {@link ArrayDeque} (スレッドセーフでない)
     * であることと、「古い時刻の除去 → 件数チェック → 記録」を不可分に行い、
     * 同時アクセスで上限を超えて許可してしまう競合を防ぐため。
     * マップ自体は {@link ConcurrentHashMap} だが、それだけでは
     * 上記の複合操作の原子性は保証されない点に注意。</p>
     *
     * @param username 判定対象のユーザー名 (ユーザーごとに独立して数える)
     * @return 直近1時間の許可件数が上限未満なら true (この呼び出しも1件として記録する)
     */
    public synchronized boolean tryAcquire(String username) {
        Instant now = Instant.now();
        Instant oneHourAgo = now.minusSeconds(3600);
        if (lastSweep.plusSeconds(60).isBefore(now)) {
            attempts.values().removeIf(q -> q.isEmpty() || q.peekLast().isBefore(oneHourAgo));
            lastSweep = now;
        }
        if (!attempts.containsKey(username) && attempts.size() >= 20_000) return false;
        Deque<Instant> times = attempts.computeIfAbsent(username, k -> new ArrayDeque<>());
        // キューは時刻の昇順に積まれているため、先頭から1時間より古いものだけ捨てればよい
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
