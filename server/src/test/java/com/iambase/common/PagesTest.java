package com.iambase.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/** 分页参数钳制：page ≥ 1，size ∈ [1, MAX_SIZE]，杜绝 size=-1 拉全表 */
class PagesTest {

    @Test
    void ordinaryParametersPassThrough() {
        Page<Void> page = Pages.of(3, 20);

        assertEquals(3, page.getCurrent());
        assertEquals(20, page.getSize());
    }

    @Test
    void pageBelowOneIsClampedToOne() {
        assertEquals(1, Pages.of(0, 10).getCurrent());
        assertEquals(1, Pages.of(-5, 10).getCurrent());
    }

    @Test
    void sizeBelowOneFallsBackToDefault() {
        // MyBatis-Plus 约定 size < 0 = 不分页；必须拦在上限之前
        assertEquals(10, Pages.of(1, 0).getSize());
        assertEquals(10, Pages.of(1, -1).getSize());
        assertEquals(10, Pages.of(1, Long.MIN_VALUE).getSize());
    }

    @Test
    void sizeIsCappedAtMax() {
        assertEquals(200, Pages.of(1, 200).getSize());
        assertEquals(200, Pages.of(1, 201).getSize());
        assertEquals(200, Pages.of(1, Integer.MAX_VALUE).getSize());
        assertEquals(200, Pages.of(1, Long.MAX_VALUE).getSize());
        assertEquals(200, Pages.MAX_SIZE);
    }

    @Test
    void everyCallReturnsAFreshPage() {
        Page<Void> first = Pages.of(1, 10);

        assertNotSame(first, Pages.of(1, 10), "Page 带总数 / 记录等可变状态，不能复用实例");
    }
}
