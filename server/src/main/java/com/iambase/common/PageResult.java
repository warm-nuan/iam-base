package com.iambase.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;
import java.util.function.Function;

public record PageResult<T>(List<T> records, long total) {

    public static <E> PageResult<E> of(Page<E> page) {
        return new PageResult<>(page.getRecords(), page.getTotal());
    }

    public static <E, T> PageResult<T> of(Page<E> page, Function<E, T> mapper) {
        return new PageResult<>(page.getRecords().stream().map(mapper).toList(), page.getTotal());
    }
}
