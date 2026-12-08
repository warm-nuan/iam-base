package com.iambase.common;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 进程内滑动窗口计数：只数窗口内的命中、按 key 隔离、条目数有上限 */
class SlidingWindowsTest {

    private final AtomicLong millis = new AtomicLong(1_000_000L);
    private final SlidingWindows windows = new SlidingWindows(millis::get);
    private static final Duration MINUTE = Duration.ofMinutes(1);

    @Test
    void countsOnlyHitsInsideTheWindow() {
        windows.hit("a", MINUTE);
        millis.addAndGet(30_000L);
        windows.hit("a", MINUTE);
        assertEquals(2, windows.count("a", MINUTE));

        millis.addAndGet(30_000L); // 第一次命中恰好满 60 秒：滑出窗口
        assertEquals(1, windows.count("a", MINUTE));
    }

    @Test
    void hitReturnsTheRunningTotal() {
        assertEquals(1, windows.hit("a", MINUTE));
        assertEquals(2, windows.hit("a", MINUTE));
    }

    @Test
    void keysAndWindowsAreIndependent() {
        windows.hit("a", MINUTE);
        windows.hit("b", MINUTE);
        assertEquals(1, windows.count("a", MINUTE));
        assertEquals(0, windows.count("c", MINUTE));
        // 同一批命中，窗口更宽就数得更多
        assertEquals(1, windows.count("a", Duration.ofMinutes(5)));
    }

    @Test
    void sizeIsTheNumberOfTrackedKeys() {
        assertEquals(0, windows.size());
        windows.hit("a", MINUTE);
        windows.hit("b", MINUTE);
        windows.hit("a", MINUTE);
        assertEquals(2, windows.size());
    }

    @Test
    void countDoesNotRecordAnything() {
        assertEquals(0, windows.count("a", MINUTE));
        assertEquals(0, windows.count("a", MINUTE));
    }

    @Test
    void staleEntriesAreSweptAndMemoryStaysBounded() {
        // 先放一批很快过期的条目
        for (int i = 0; i < 5_000; i++) {
            windows.hit("old-" + i, Duration.ofSeconds(1));
        }
        millis.addAndGet(60_000L);
        // 再放一批冲到硬上限之上：整体清空而不是无限增长
        for (int i = 0; i < 100_001; i++) {
            windows.hit("flood-" + i, Duration.ofHours(1));
        }
        millis.addAndGet(1);

        // 硬上限之后从干净状态重新计数
        assertEquals(1, windows.hit("probe", MINUTE));
        // 冲刷期间映射被反复整体清空：表里不会留着十万个条目
        assertTrue(windows.size() <= 1, "条目数仍在上限之上: " + windows.size());
    }
}
