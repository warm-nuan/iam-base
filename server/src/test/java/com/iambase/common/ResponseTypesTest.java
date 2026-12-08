package com.iambase.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 统一响应包装 R、分页包装 PageResult 与业务异常 BizException 的约定 */
class ResponseTypesTest {

    record Item(long id, String name) {}

    @Test
    void successCarriesCodeZeroAndPayload() {
        R<Item> r = R.ok(new Item(1, "a"));
        assertEquals(0, r.code());
        assertEquals("ok", r.msg());
        assertEquals(new Item(1, "a"), r.data());

        R<Void> empty = R.ok();
        assertEquals(0, empty.code());
        assertNull(empty.data());
    }

    @Test
    void failureCarriesBusinessCodeAndMessageWithoutData() {
        R<Void> r = R.fail(423, "账号已锁定");
        assertEquals(423, r.code());
        assertEquals("账号已锁定", r.msg());
        assertNull(r.data());
    }

    @Test
    void pageResultKeepsRecordsAndTotal() {
        Page<Item> page = new Page<>(2, 10, 25);
        page.setRecords(List.of(new Item(1, "a"), new Item(2, "b")));

        PageResult<Item> result = PageResult.of(page);
        assertEquals(List.of(new Item(1, "a"), new Item(2, "b")), result.records());
        assertEquals(25, result.total()); // long：JSON 里保持数字，供分页组件使用
    }

    @Test
    void pageResultMapsRecordsAndKeepsTotal() {
        Page<Item> page = new Page<>(1, 10, 25);
        page.setRecords(List.of(new Item(1, "a"), new Item(2, "b")));

        PageResult<String> result = PageResult.of(page, Item::name);
        assertEquals(List.of("a", "b"), result.records());
        assertEquals(25, result.total());
    }

    @Test
    void pageResultOfEmptyPage() {
        PageResult<Item> result = PageResult.of(new Page<>(3, 10, 11));
        assertEquals(List.of(), result.records());
        assertEquals(11, result.total());
    }

    @Test
    void bizExceptionDefaultsToCode400WithoutMessageKey() {
        BizException plain = new BizException("用户名已存在");
        assertEquals(400, plain.getCode());
        assertEquals("用户名已存在", plain.getMessage());
        assertNull(plain.getMsgKey());
        assertEquals(0, plain.getArgs().length);

        BizException coded = new BizException(401, "未登录");
        assertEquals(401, coded.getCode());
        assertNull(coded.getMsgKey());
    }

    @Test
    void bizExceptionCarriesMessageKeyAndFormatArgs() {
        BizException keyed = new BizException("账号或密码错误…", "login.badCredentials", 2, 6, 24L, 0L);
        assertEquals(400, keyed.getCode());
        assertEquals("login.badCredentials", keyed.getMsgKey());
        assertArrayEquals(new Object[]{2, 6, 24L, 0L}, keyed.getArgs());

        BizException locked = new BizException(423, "已锁定", "login.locked", 6, 24L, 0L);
        assertEquals(423, locked.getCode());
        assertArrayEquals(new Object[]{6, 24L, 0L}, locked.getArgs());
    }
}
