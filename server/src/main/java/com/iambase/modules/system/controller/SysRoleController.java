package com.iambase.modules.system.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.PageResult;
import com.iambase.common.R;
import com.iambase.modules.audit.AuditLog;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.service.SysRoleService;
import com.iambase.security.AuthContext;
import com.iambase.security.RequiresPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/roles")
public class SysRoleController {

    private final SysRoleService roleService;

    public SysRoleController(SysRoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping
    @RequiresPermission("role:list")
    public R<PageResult<SysRole>> page(@RequestParam(defaultValue = "1") long page,
                                       @RequestParam(defaultValue = "10") long size,
                                       @RequestParam(required = false) String keyword) {
        Page<SysRole> result = roleService.page(page, size, keyword);
        return R.ok(PageResult.of(result));
    }

    /** 用户编辑弹窗用的全量启用角色 */
    @GetMapping("/all")
    @RequiresPermission("role:list")
    public R<List<SysRole>> listAll() {
        return R.ok(roleService.listAll());
    }

    public record CreateReq(@NotBlank @Pattern(regexp = "^[a-z0-9_]{2,32}$", message = "2-32位小写字母数字下划线")
                            String code,
                            @NotBlank @Size(max = 64, message = "角色名最长64字符") String name,
                            Integer sort,
                            @Min(value = 0, message = "状态只能是 0 或 1") @Max(value = 1, message = "状态只能是 0 或 1")
                            Integer status,
                            @Size(max = 255, message = "备注最长255字符") String remark) {}

    @PostMapping
    @RequiresPermission("role:create")
    @AuditLog(module = "角色管理", action = "创建角色", unmasked = "code") // 角色编码不是凭据
    public R<Void> create(@Valid @RequestBody CreateReq req) {
        roleService.create(req.code(), req.name(), req.sort(), req.status(), req.remark());
        return R.ok();
    }

    public record UpdateReq(@NotNull Long id,
                            @Size(max = 64, message = "角色名最长64字符") String name, Integer sort,
                            @Min(value = 0, message = "状态只能是 0 或 1") @Max(value = 1, message = "状态只能是 0 或 1")
                            Integer status,
                            @Size(max = 255, message = "备注最长255字符") String remark) {}

    @PutMapping
    @RequiresPermission("role:update")
    @AuditLog(module = "角色管理", action = "更新角色", unmasked = "code")
    public R<Void> update(@Valid @RequestBody UpdateReq req) {
        roleService.update(req.id(), req.name(), req.sort(), req.status(), req.remark());
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("role:delete")
    @AuditLog(module = "角色管理", action = "删除角色")
    public R<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return R.ok();
    }

    public record MenusReq(@NotNull List<Long> menuIds) {}

    @GetMapping("/{id}/menus")
    @RequiresPermission("role:list")
    public R<List<Long>> menuIds(@PathVariable Long id) {
        return R.ok(roleService.menuIdsOf(id));
    }

    @PutMapping("/{id}/menus")
    @RequiresPermission("role:assign")
    @AuditLog(module = "角色管理", action = "分配权限")
    public R<Void> assignMenus(@PathVariable Long id, @Valid @RequestBody MenusReq req) {
        roleService.assignMenus(id, req.menuIds(), AuthContext.get().userId());
        return R.ok();
    }
}
