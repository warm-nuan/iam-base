package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.Pages;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.mapper.SysAuditLogMapper;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import org.springframework.stereotype.Service;

/** 管理端日志查询：操作审计（sys_audit_log）与登录日志（sys_login_log） */
@Service
public class SysLogService {

    private final SysAuditLogMapper auditLogMapper;
    private final SysLoginLogMapper loginLogMapper;

    public SysLogService(SysAuditLogMapper auditLogMapper, SysLoginLogMapper loginLogMapper) {
        this.auditLogMapper = auditLogMapper;
        this.loginLogMapper = loginLogMapper;
    }

    public Page<SysAuditLog> auditPage(long page, long size, String username,
                                       String module, Integer status) {
        return auditLogMapper.selectPage(Pages.of(page, size),
                Wrappers.<SysAuditLog>lambdaQuery()
                        .like(username != null && !username.isBlank(), SysAuditLog::getUsername, username)
                        .like(module != null && !module.isBlank(), SysAuditLog::getModule, module)
                        .eq(status != null, SysAuditLog::getStatus, status)
                        .orderByDesc(SysAuditLog::getId));
    }

    public Page<SysLoginLog> loginPage(long page, long size, String username, Integer success) {
        return loginLogMapper.selectPage(Pages.of(page, size),
                Wrappers.<SysLoginLog>lambdaQuery()
                        .like(username != null && !username.isBlank(), SysLoginLog::getUsername, username)
                        .eq(success != null, SysLoginLog::getSuccess, success)
                        .orderByDesc(SysLoginLog::getId));
    }
}
