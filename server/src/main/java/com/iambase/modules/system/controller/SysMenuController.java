package com.iambase.modules.system.controller;

import com.iambase.common.R;
import com.iambase.modules.audit.AuditLog;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.service.SysMenuService;
import com.iambase.security.RequiresPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/menus")
public class SysMenuController {

    private final SysMenuService menuService;

    public SysMenuController(SysMenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping
    @RequiresPermission("menu:list")
    public R<List<SysMenuService.MenuNode>> tree() {
        return R.ok(menuService.fullTree());
    }

    public record MenuReq(Long id, Long parentId, @NotBlank String name,
                          @NotNull Integer menuType, String path, String component,
                          String perms, String icon, Integer sort,
                          Integer visible, Integer status) {}

    private static SysMenu toEntity(MenuReq req) {
        SysMenu menu = new SysMenu();
        menu.setId(req.id());
        menu.setParentId(req.parentId() == null ? 0L : req.parentId());
        menu.setName(req.name());
        menu.setMenuType(req.menuType());
        menu.setPath(req.path() == null ? "" : req.path());
        menu.setComponent(req.component() == null ? "" : req.component());
        menu.setPerms(req.perms() == null ? "" : req.perms());
        menu.setIcon(req.icon() == null ? "" : req.icon());
        menu.setSort(req.sort() == null ? 0 : req.sort());
        menu.setVisible(req.visible() == null ? 1 : req.visible());
        menu.setStatus(req.status() == null ? 1 : req.status());
        return menu;
    }

    @PostMapping
    @RequiresPermission("menu:create")
    @AuditLog(module = "菜单管理", action = "创建菜单")
    public R<Void> create(@Valid @RequestBody MenuReq req) {
        menuService.create(toEntity(req));
        return R.ok();
    }

    @PutMapping
    @RequiresPermission("menu:update")
    @AuditLog(module = "菜单管理", action = "更新菜单")
    public R<Void> update(@Valid @RequestBody MenuReq req) {
        if (req.id() == null) {
            throw new com.iambase.common.BizException("更新菜单必须携带 id", "menu.updateNeedsId");
        }
        menuService.update(toEntity(req));
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @RequiresPermission("menu:delete")
    @AuditLog(module = "菜单管理", action = "删除菜单")
    public R<Void> delete(@PathVariable Long id) {
        menuService.delete(id);
        return R.ok();
    }
}
