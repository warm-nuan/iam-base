package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.security.PrivilegeGuard;
import com.iambase.modules.system.entity.SysRoleMenu;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final PrivilegeGuard privilegeGuard;

    public SysMenuService(SysMenuMapper menuMapper, SysRoleMapper roleMapper,
                          SysRoleMenuMapper roleMenuMapper, PrivilegeGuard privilegeGuard) {
        this.menuMapper = menuMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.privilegeGuard = privilegeGuard;
    }

    /** 菜单管理页用的全量树：按库里的原样返回（含按钮、隐藏与停用的菜单），否则停用后就再也改不回来 */
    public List<MenuNode> fullTree() {
        List<SysMenu> all = menuMapper.selectList(
                Wrappers.<SysMenu>lambdaQuery().orderByAsc(SysMenu::getSort));
        return buildTree(all, false);
    }

    /** 当前登录用户的前端动态菜单树（目录+页面，仅启用且可见） */
    public List<MenuNode> userTree(long userId) {
        List<String> roleCodes = roleMapper.selectRoleCodesByUserId(userId);
        // 不过滤 status：停用的父菜单要留在候选集里，它的子菜单才知道该跟着一起收起
        List<SysMenu> menus = roleCodes.contains("super_admin")
                ? menuMapper.selectList(Wrappers.<SysMenu>lambdaQuery().orderByAsc(SysMenu::getSort))
                : menuMapper.selectMenusByUserId(userId);
        return buildTree(menus, true);
    }

    /**
     * 组树。{@code forRouting} 时只保留启用且可见的目录 / 页面。
     *
     * <p>根节点 = 父级为空 / 0，或者父级<b>不在候选集里</b>的菜单（后者提升为根：角色只绑了子页面、
     * 父级已被删除时，页面不至于整块消失）。父级在候选集里但被过滤掉的（停用 / 隐藏 / 按钮）
     * 不算根——它和它的子树一起收起，这样停用一个目录就等于隐藏它下面的全部页面。</p>
     */
    private List<MenuNode> buildTree(List<SysMenu> menus, boolean forRouting) {
        List<SysMenu> kept = menus.stream()
                .filter(m -> !forRouting || routable(m))
                .toList();
        Set<Long> present = menus.stream().map(SysMenu::getId).collect(Collectors.toSet());
        Map<Long, List<SysMenu>> byParent = kept.stream()
                .collect(Collectors.groupingBy(m -> m.getParentId() == null ? 0L : m.getParentId()));
        return toNodes(kept.stream()
                        .filter(m -> m.getParentId() == null || m.getParentId() == 0
                                || !present.contains(m.getParentId()))
                        .toList(),
                byParent);
    }

    /** 能进前端路由的节点：启用、可见，且是目录或页面（按钮只用于权限，不占路由） */
    private static boolean routable(SysMenu menu) {
        return menu.getStatus() != null && menu.getStatus() == 1
                && menu.getMenuType() != null && menu.getMenuType() <= 2
                && Integer.valueOf(1).equals(menu.getVisible());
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
        if (menu.getMenuType() == null || menu.getMenuType() < 1 || menu.getMenuType() > 3) {
            throw new BizException("菜单类型只能是 1（目录）/ 2（菜单）/ 3（按钮）", "menu.badType");
        }
        if (menu.getMenuType() == 2 && isBlank(menu.getPath())) {
            throw new BizException("菜单类型必须填写路由地址", "menu.pathRequired");
        }
        if (menu.getParentId() != 0 && liesUnder(menu.getParentId(), menu.getId())) {
            throw new BizException("上级菜单不能是自己的子菜单", "menu.parentInSubtree");
        }
        menuMapper.insert(menu);
    }

    @Transactional
    public void update(SysMenu menu, Long operatorId) {
        requireMenu(menu.getId());
        if (menu.getId().equals(menu.getParentId())) {
            throw new BizException("上级菜单不能是自己", "menu.selfParent");
        }
        // 只拦「自己 → 自己的子孙」不够：把父级改成自己的子节点同样成环。成环的菜单
        // 父节点都存在、都不是根，会从所有树里消失，连菜单管理页都看不到，只能改库恢复
        if (menu.getParentId() != 0 && liesUnder(menu.getParentId(), menu.getId())) {
            throw new BizException("上级菜单不能是自己的子菜单", "menu.parentInSubtree");
        }
        // 非超管不能把权限标识改成自己没有的：否则编辑一条自己持有的菜单即可提权
        privilegeGuard.checkMenuPerms(menu.getPerms(), operatorId);
        menuMapper.updateById(menu);
    }

    /** candidate 是否位于 ancestor 之下（沿父链上溯；visited 兜底已有的环） */
    boolean liesUnder(Long candidateId, Long ancestorId) {
        if (candidateId == null || ancestorId == null) {
            return false; // 新建菜单还没有 id，谈不上成环
        }
        if (candidateId.equals(ancestorId)) {
            return true;
        }
        Set<Long> seen = new HashSet<>();
        Long current = candidateId;
        while (current != null && current != 0 && seen.add(current)) {
            SysMenu node = menuMapper.selectById(current);
            if (node == null) {
                return false;
            }
            current = node.getParentId() == null ? 0L : node.getParentId();
            if (current.equals(ancestorId)) {
                return true;
            }
        }
        return false;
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
