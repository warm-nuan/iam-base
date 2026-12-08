package com.iambase.modules.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.Formats;
import com.iambase.common.PageResult;
import com.iambase.common.R;
import com.iambase.common.StrongPassword;
import com.iambase.modules.audit.AuditLog;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.security.AuthContext;
import com.iambase.security.RequiresPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class SysUserController {

    private final SysUserService userService;

    public SysUserController(SysUserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @RequiresPermission("user:list")
    public R<PageResult<SysUser>> page(@RequestParam(defaultValue = "1") long page,
                                       @RequestParam(defaultValue = "10") long size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) Integer status) {
        Page<SysUser> result = userService.page(page, size, keyword, status);
        return R.ok(PageResult.of(result));
    }

    public record CreateReq(@NotBlank @Pattern(regexp = "^[a-zA-Z0-9_]{3,32}$", message = "3-32位字母数字下划线")
                            String username,
                            @NotBlank @StrongPassword String password,
                            @Size(max = 64, message = "昵称最长64字符") String nickname,
                            @Pattern(regexp = Formats.EMAIL, message = "邮箱格式不正确") String email,
                            @Pattern(regexp = Formats.PHONE, message = "手机号格式不正确") String phone,
                            List<Long> roleIds) {}

    @PostMapping
    @RequiresPermission("user:create")
    @AuditLog(module = "用户管理", action = "创建用户")
    public R<Void> create(@Valid @RequestBody CreateReq req) {
        userService.create(req.username(), req.password(), req.nickname(),
                req.email(), req.phone(), req.roleIds(), AuthContext.get().userId());
        return R.ok();
    }

    public record UpdateReq(@NotNull Long id,
                            @Size(max = 64, message = "昵称最长64字符") String nickname,
                            @Pattern(regexp = Formats.EMAIL, message = "邮箱格式不正确") String email,
                            @Pattern(regexp = Formats.PHONE, message = "手机号格式不正确") String phone,
                            @Min(value = 0, message = "状态只能是 0 或 1") @Max(value = 1, message = "状态只能是 0 或 1")
                            Integer status) {}

    @PutMapping
    @RequiresPermission("user:update")
    @AuditLog(module = "用户管理", action = "更新用户")
    public R<Void> update(@Valid @RequestBody UpdateReq req) {
        userService.update(req.id(), req.nickname(), req.email(), req.phone(), req.status(),
                AuthContext.get().userId());
        return R.ok();
    }

    public record PasswordReq(@NotBlank @StrongPassword String password) {}

    @PutMapping("/{id}/password")
    @RequiresPermission("user:resetpwd")
    @AuditLog(module = "用户管理", action = "重置密码")
    public R<Void> resetPassword(@PathVariable Long id, @Valid @RequestBody PasswordReq req) {
        userService.resetPassword(id, req.password(), AuthContext.get().userId());
        return R.ok();
    }

    @PutMapping("/{id}/unlock")
    @RequiresPermission("user:unlock")
    @AuditLog(module = "用户管理", action = "解锁登录")
    public R<Void> unlock(@PathVariable Long id) {
        userService.unlock(id);
        return R.ok();
    }

    public record RolesReq(@NotNull List<Long> roleIds) {}

    @PutMapping("/{id}/roles")
    @RequiresPermission("user:update")
    @AuditLog(module = "用户管理", action = "分配角色")
    public R<Void> assignRoles(@PathVariable Long id, @Valid @RequestBody RolesReq req) {
        userService.assignRoles(id, req.roleIds(), AuthContext.get().userId());
        return R.ok();
    }

    @GetMapping("/{id}/roles")
    @RequiresPermission("user:list")
    public R<List<Long>> roleIds(@PathVariable Long id) {
        return R.ok(userService.roleIdsOf(id));
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("user:delete")
    @AuditLog(module = "用户管理", action = "删除用户")
    public R<Void> delete(@PathVariable Long id) {
        userService.delete(id, AuthContext.get().userId());
        return R.ok();
    }
}
