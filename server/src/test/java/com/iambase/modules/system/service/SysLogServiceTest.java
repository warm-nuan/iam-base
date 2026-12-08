package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.mapper.SysAuditLogMapper;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 管理端日志查询：筛选条件透传、分页钳制，日志只读不改 */
@ExtendWith(MockitoExtension.class)
class SysLogServiceTest {

    @Mock
    private SysAuditLogMapper auditLogMapper;
    @Mock
    private SysLoginLogMapper loginLogMapper;

    private SysLogService service;

    @BeforeEach
    void setUp() {
        service = new SysLogService(auditLogMapper, loginLogMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditPageFiltersByUsernameModuleAndStatusNewestFirst() {
        Page<SysAuditLog> result = new Page<>();
        when(auditLogMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.auditPage(2, 50, "ops", "用户管理", 0));

        ArgumentCaptor<Page<SysAuditLog>> page = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<Wrapper<SysAuditLog>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(auditLogMapper).selectPage(page.capture(), query.capture());
        assertEquals(2, page.getValue().getCurrent());
        assertEquals(50, page.getValue().getSize());
        String sql = TestSupport.sql(query.getValue());
        assertTrue(sql.contains("username LIKE") && sql.contains("module LIKE"), sql);
        assertTrue(sql.contains("status ="), sql);
        assertTrue(sql.contains("ORDER BY id DESC"), sql);
        assertTrue(TestSupport.params(query.getValue()).contains("%ops%"));
        assertTrue(TestSupport.params(query.getValue()).contains("%用户管理%"));
        assertTrue(TestSupport.params(query.getValue()).contains(0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditPageWithoutFiltersListsEverythingWithinTheSizeCap() {
        Page<SysAuditLog> result = new Page<>();
        when(auditLogMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.auditPage(1, 100_000, "", "  ", null));

        ArgumentCaptor<Page<SysAuditLog>> page = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<Wrapper<SysAuditLog>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(auditLogMapper).selectPage(page.capture(), query.capture());
        assertEquals(200, page.getValue().getSize(), "日志表只会越来越大，size 必须有上限");
        String sql = TestSupport.sql(query.getValue());
        assertFalse(sql.contains("LIKE"), sql);
        assertFalse(sql.contains("status"), sql);
        assertTrue(sql.contains("ORDER BY id DESC"), sql);
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginPageFiltersByUsernameAndOutcome() {
        Page<SysLoginLog> result = new Page<>();
        when(loginLogMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.loginPage(1, 10, "admin", 0));

        ArgumentCaptor<Wrapper<SysLoginLog>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(loginLogMapper).selectPage(any(), query.capture());
        String sql = TestSupport.sql(query.getValue());
        assertTrue(sql.contains("username LIKE") && sql.contains("success ="), sql);
        assertTrue(sql.contains("ORDER BY id DESC"), sql);
        assertTrue(TestSupport.params(query.getValue()).contains("%admin%"));
        assertTrue(TestSupport.params(query.getValue()).contains(0));
    }
}
