package com.iambase.common;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 进程内的滑动窗口计数：某个 key 在「最近 window 时长」内发生了多少次。
 *
 * <p>用于按来源限流——登录失败的来源 IP、短信验证码的目标手机号。内存实现，
 * 重启清零、多实例各自计数（阈值相当于放大 N 倍）；需要跨实例一致时换成 Redis 同名实现。</p>
 *
 * <p>容量有上限：条目数超过 {@value #SWEEP_AT} 时清掉已过期的条目；仍超过
 * {@value #HARD_CAP}（攻击者用大量不同的 key 冲刷）则整体清空——限流短暂失效，
 * 但内存不会被打爆。</p>
 */
@Component
public class SlidingWindows {

    private static final int SWEEP_AT = 4_096;
    private static final int HARD_CAP = 100_000;

    private record Window(Deque<Long> hits, long windowMillis) {
        long last() {
            return hits.isEmpty() ? 0L : hits.peekLast();
        }
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    @Autowired
    public SlidingWindows() {
        this(System::currentTimeMillis);
    }

    /** 注入时钟（测试里推进时间用） */
    public SlidingWindows(LongSupplier clock) {
        this.clock = clock;
    }

    /** 最近 window 内的次数（不计入新命中） */
    public synchronized long count(String key, Duration window) {
        long now = clock.getAsLong();
        Window w = windows.get(key);
        if (w == null) {
            return 0;
        }
        return w.hits.stream().filter(t -> t > now - w.windowMillis()).count();
    }

    /** 记一次命中，返回窗口内的累计次数 */
    public synchronized long hit(String key, Duration window) {
        long now = clock.getAsLong();
        long windowMillis = window.toMillis();
        Window w = windows.computeIfAbsent(key, k -> new Window(new ArrayDeque<>(), windowMillis));
        w.hits.addLast(now);
        evict(w, now);
        if (windows.size() > SWEEP_AT) {
            sweep(now);
        }
        return w.hits.size();
    }

    /** 当前跟踪的 key 数（容量上限的观测口） */
    public synchronized int size() {
        return windows.size();
    }

    private static void evict(Window w, long now) {
        while (!w.hits.isEmpty() && w.hits.peekFirst() <= now - w.windowMillis()) {
            w.hits.pollFirst();
        }
    }

    private void sweep(long now) {
        windows.entrySet().removeIf(e -> e.getValue().last() <= now - e.getValue().windowMillis());
        if (windows.size() > HARD_CAP) {
            windows.clear();
        }
    }
}
