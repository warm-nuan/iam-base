package com.iambase.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

/**
 * 分页参数的统一出口：page 最小为 1，size 夹在 [1, MAX_SIZE]。
 * MyBatis-Plus 约定 size &lt; 0 表示「不分页、全表返回」，而 size 直接来自请求参数——
 * 不设上限的话，一个 size=-1 或 size=99999999 就能把整张表拉走。
 */
public final class Pages {

    /** 单页上限：管理端列表最大可选 100，留一倍余量 */
    public static final long MAX_SIZE = 200;

    private static final long DEFAULT_SIZE = 10;

    private Pages() {}

    public static <T> Page<T> of(long page, long size) {
        return Page.of(Math.max(page, 1), size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE));
    }
}
