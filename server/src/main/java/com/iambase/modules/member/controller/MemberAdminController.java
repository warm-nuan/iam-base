package com.iambase.modules.member.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.PageResult;
import com.iambase.common.R;
import com.iambase.modules.audit.AuditLog;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.service.MemberMgmtService;
import com.iambase.security.RequiresPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理后台的会员管理接口。
 */
@RestController
@RequestMapping("/api/admin/members")
public class MemberAdminController {

    private final MemberMgmtService mgmtService;

    public MemberAdminController(MemberMgmtService mgmtService) {
        this.mgmtService = mgmtService;
    }

    @GetMapping
    @RequiresPermission("member:list")
    public R<PageResult<MemberUser>> page(@RequestParam(defaultValue = "1") long page,
                                          @RequestParam(defaultValue = "10") long size,
                                          @RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) String phone,
                                          @RequestParam(required = false) Integer status) {
        Page<MemberUser> result = mgmtService.page(page, size, keyword, phone, status);
        return R.ok(PageResult.of(result));
    }

    public record StatusReq(@NotNull @Min(value = 0, message = "状态只能是 0 或 1") @Max(value = 1, message = "状态只能是 0 或 1")
                            Integer status) {}

    @PutMapping("/{id}/status")
    @RequiresPermission("member:update")
    @AuditLog(module = "会员管理", action = "更新状态")
    public R<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody StatusReq req) {
        mgmtService.updateStatus(id, req.status());
        return R.ok();
    }

    public record PasswordReq(@NotBlank @Size(min = 6, max = 32, message = "密码长度6-32位")
                              String password) {}

    @PutMapping("/{id}/password")
    @RequiresPermission("member:resetpwd")
    @AuditLog(module = "会员管理", action = "重置密码")
    public R<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody PasswordReq req) {
        mgmtService.resetPassword(id, req.password());
        return R.ok();
    }

    @PutMapping("/{id}/unlock")
    @RequiresPermission("member:unlock")
    @AuditLog(module = "会员管理", action = "解锁登录")
    public R<Void> unlock(@PathVariable Long id) {
        mgmtService.unlock(id);
        return R.ok();
    }

    @GetMapping("/{id}/auths")
    @RequiresPermission("member:list")
    public R<List<MemberAuth>> auths(@PathVariable Long id) {
        return R.ok(mgmtService.authsOf(id));
    }

    @DeleteMapping("/{id}/auths/{authId}")
    @RequiresPermission("member:unbind")
    @AuditLog(module = "会员管理", action = "解绑身份")
    public R<Void> unbindAuth(@PathVariable Long id, @PathVariable Long authId) {
        mgmtService.unbindAuth(id, authId);
        return R.ok();
    }

    @GetMapping("/{id}/logs")
    @RequiresPermission("member:log")
    public R<PageResult<MemberLoginLog>> loginLogs(@PathVariable Long id,
                                                   @RequestParam(defaultValue = "1") long page,
                                                   @RequestParam(defaultValue = "10") long size) {
        Page<MemberLoginLog> result = mgmtService.loginLogs(id, page, size);
        return R.ok(PageResult.of(result));
    }
}
