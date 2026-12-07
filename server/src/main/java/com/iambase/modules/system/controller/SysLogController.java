package com.iambase.modules.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.PageResult;
import com.iambase.common.R;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.service.SysLogService;
import com.iambase.security.RequiresPermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 管理端日志查询：操作审计日志 / 管理员登录日志（只读，无 @AuditLog） */
@RestController
@RequestMapping("/api/admin/logs")
public class SysLogController {

    private final SysLogService logService;

    public SysLogController(SysLogService logService) {
        this.logService = logService;
    }

    @GetMapping("/audit")
    @RequiresPermission("audit:list")
    public R<PageResult<SysAuditLog>> auditPage(@RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "10") long size,
                                                @RequestParam(required = false) String username,
                                                @RequestParam(required = false) String module,
                                                @RequestParam(required = false) Integer status) {
        Page<SysAuditLog> result = logService.auditPage(page, size, username, module, status);
        return R.ok(PageResult.of(result));
    }

    @GetMapping("/login")
    @RequiresPermission("audit:login")
    public R<PageResult<SysLoginLog>> loginPage(@RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "10") long size,
                                                @RequestParam(required = false) String username,
                                                @RequestParam(required = false) Integer success) {
        Page<SysLoginLog> result = logService.loginPage(page, size, username, success);
        return R.ok(PageResult.of(result));
    }
}
