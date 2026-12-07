package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.entity.SysRoleMenu;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SysMenuService {

    /** 返回给前端的菜单树节点 */
    public record MenuNode(Long id, Long parentId, String name, Integer menuType,
                           String path, String component, String perms, String icon,
                           Integer sort, Integer visible, List<MenuNode> children) {}

    private final SysMenuMapper menuMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;

    public SysMenuService(SysMenuMapper menuMapper, SysRoleMapper roleMapper,
                          SysRoleMenuMapper roleMenuMapper) {
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
    }

    /** 菜单管理页用的全量树（含按钮、含隐藏） */
    public List<MenuNode> fullTree() {
        List<SysMenu> all = menuMapper.selectList(
                Wrappers.<SysMenu>lambdaQuery().orderByAsc(SysMenu::getSort));
        return buildTree(all, false);
    }

    /** 当前登录用户的前端动态菜单树（目录+页面，仅可见） */
    public List<MenuNode> userTree(long userId) {
        List<String> roleCodes = roleMapper.selectRoleCodesByUserId(userId);
        List<SysMenu> menus = roleCodes.contains("super_admin")
                ? menuMapper.selectList(Wrappers.<SysMenu>lambdaQuery()
                        .eq(SysMenu::getStatus, 1).orderByAsc(SysMenu::getSort))
                : menuMapper.selectMenusByUserId(userId);
        return buildTree(menus, true);
    }

    private List<MenuNode> buildTree(List<SysMenu> menus, boolean forRouting) {
        List<SysMenu> filtered = menus.stream()
                .filter(m -> m.getStatus() != null && m.getStatus() == 1)
                .filter(m -> !forRouting || (m.getMenuType() != null && m.getMenuType() <= 2
                        && Integer.valueOf(1).equals(m.getVisible())))
                .toList();
        Map<Long, List<SysMenu>> byParent = filtered.stream()
                .collect(Collectors.groupingBy(m -> m.getParentId() == null ? 0L : m.getParentId()));
        return toNodes(filtered.stream()
                        .filter(m -> m.getParentId() == null || m.getParentId() == 0
                                || !filtered.stream().anyMatch(x -> x.getId().equals(m.getParentId())))
                        .toList(),
                byParent);
    }

    private List<MenuNode> toNodes(List<SysMenu> roots, Map<Long, List<SysMenu>> byParent) {
        List<MenuNode> nodes = new ArrayList<>();
        for (SysMenu menu : roots) {
            List<MenuNode> children = toNodes(
                    byParent.getOrDefault(menu.getId(), List.of()), byParent);
            nodes.add(new MenuNode(menu.getId(), menu.getParentId(), menu.getName(),
                    menu.getMenuType(), menu.getPath(), menu.getComponent(), menu.getPerms(),
                    menu.getIcon(), menu.getSort(), menu.getVisible(), children));
        }
        return nodes;
    }

    @Transactional
    public void create(SysMenu menu) {
        if (menu.getParentId() == null) {
            menu.setParentId(0L);
        }
        if (menu.getParentId() != 0) {
            requireMenu(menu.getParentId());
        }
        if (menu.getMenuType() != null && menu.getMenuType() == 2 && isBlank(menu.getPath())) {
            throw new BizException("菜单类型必须填写路由地址", "menu.pathRequired");
        }
        menuMapper.insert(menu);
    }

    @Transactional
    public void update(SysMenu menu) {
        requireMenu(menu.getId());
        if (menu.getId().equals(menu.getParentId())) {
            throw new BizException("上级菜单不能是自己", "menu.selfParent");
        }
        menuMapper.updateById(menu);
    }

    @Transactional
    public void delete(Long id) {
        requireMenu(id);
        Long children = menuMapper.selectCount(
                Wrappers.<SysMenu>lambdaQuery().eq(SysMenu::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException("存在子菜单，请先删除子菜单", "menu.hasChildren");
        }
        menuMapper.deleteById(id);
        roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getMenuId, id));
    }

    private void requireMenu(Long id) {
        if (menuMapper.selectById(id) == null) {
            throw new BizException("菜单不存在", "menu.notFound");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
