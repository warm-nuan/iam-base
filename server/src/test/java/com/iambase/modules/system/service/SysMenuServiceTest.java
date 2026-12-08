package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.security.PrivilegeGuard;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SysMenuServiceTest {

    @Mock
    private SysMenuMapper menuMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysRoleMenuMapper roleMenuMapper;
    @Mock
    private PrivilegeGuard privilegeGuard;

    private SysMenuService service;

    @BeforeEach
    void setUp() {
        service = new SysMenuService(menuMapper, roleMapper, roleMenuMapper, privilegeGuard);
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    private static SysMenu menu(long id, Long parentId, int type, int visible, Integer status) {
        SysMenu menu = new SysMenu();
        menu.setId(id);
        menu.setParentId(parentId);
        menu.setName("菜单" + id);
        menu.setMenuType(type);
        menu.setPath(type == 2 ? "/page/" + id : "");
        menu.setComponent(type == 2 ? "page" + id + "/index" : "");
        menu.setPerms(type == 3 ? "perm:" + id : "");
        menu.setVisible(visible);
        menu.setStatus(status);
        menu.setSort((int) id);
        return menu;
    }

    private static List<Long> ids(List<SysMenuService.MenuNode> nodes) {
        return nodes.stream().map(SysMenuService.MenuNode::id).toList();
    }

    /** 目录 1 → 页面 2 → 按钮 3；目录 1 → 页面 4（隐藏）；目录 6（停用） */
    private List<SysMenu> sampleMenus() {
        return List.of(
                menu(1L, 0L, 1, 1, 1),
                menu(2L, 1L, 2, 1, 1),
                menu(3L, 2L, 3, 1, 1),
                menu(4L, 1L, 2, 0, 1),
                menu(5L, 1L, 2, 1, 0),
                menu(6L, 0L, 1, 1, 0));
    }

    // ────────────────────────── 树 ──────────────────────────

    @Test
    void fullTreeReturnsEverythingAsStoredIncludingDisabledAndHidden() {
        // 菜单管理页要能改回停用 / 隐藏的菜单，所以这里不做任何过滤
        when(menuMapper.selectList(any())).thenReturn(sampleMenus());

        List<SysMenuService.MenuNode> tree = service.fullTree();

        assertEquals(List.of(1L, 6L), ids(tree), "停用的 6 也以根的身份出现，否则改不回来");
        SysMenuService.MenuNode root = tree.get(0);
        assertEquals(List.of(2L, 4L, 5L), ids(root.children()), "隐藏的 4、停用的 5 照常列出");
        assertEquals(List.of(3L), ids(root.children().get(0).children()), "按钮也要能被编辑");
        assertEquals(0, root.children().get(1).visible());
        assertEquals("/page/2", root.children().get(0).path());
        assertEquals("perm:3", root.children().get(0).children().get(0).perms());
        assertEquals(0L, root.parentId());
        assertEquals(List.of(), tree.get(1).children());
    }

    @Test
    void routingTreeHidesButtonsInvisibleAndDisabledMenus() {
        when(roleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of("ops"));
        when(menuMapper.selectMenusByUserId(9L)).thenReturn(sampleMenus());

        List<SysMenuService.MenuNode> tree = service.userTree(9L);

        assertEquals(List.of(1L), ids(tree));
        assertEquals(List.of(2L), ids(tree.get(0).children()), "隐藏的 4、停用的 5 和 6 不进路由");
        assertEquals(List.of(), tree.get(0).children().get(0).children(), "按钮不进路由");
    }

    @Test
    void aDisabledParentTakesItsWholeSubtreeOutOfTheRoutingTree() {
        // 停用一个目录 = 隐藏它下面的全部页面，而不是把子页面顶到侧边栏最上层
        when(roleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of("ops"));
        when(menuMapper.selectMenusByUserId(9L)).thenReturn(List.of(
                menu(1L, 0L, 1, 1, 1),
                menu(2L, 1L, 1, 1, 0),
                menu(3L, 2L, 2, 1, 1),
                menu(4L, 3L, 2, 1, null))); // status 为空同样视为停用

        List<SysMenuService.MenuNode> tree = service.userTree(9L);

        assertEquals(List.of(1L), ids(tree));
        assertEquals(List.of(), tree.get(0).children());
    }

    @Test
    void aHiddenParentTakesItsWholeSubtreeOutOfTheRoutingTree() {
        when(roleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of("ops"));
        when(menuMapper.selectMenusByUserId(9L)).thenReturn(List.of(
                menu(1L, 0L, 1, 1, 1),
                menu(2L, 1L, 1, 0, 1),
                menu(3L, 2L, 2, 1, 1)));

        List<SysMenuService.MenuNode> tree = service.userTree(9L);

        assertEquals(List.of(1L), ids(tree));
        assertEquals(List.of(), tree.get(0).children());
    }

    @Test
    void orphansWhoseParentIsNotInTheCandidateSetArePromotedToRoots() {
        // 父级不在候选集里（角色只绑了子页面、父级已被删除）：提升为根，页面不至于整块消失
        when(menuMapper.selectList(any())).thenReturn(List.of(
                menu(2L, 99L, 2, 1, 1),
                menu(7L, null, 2, 1, 1),
                menu(8L, 0L, 1, 1, 1),
                menu(9L, 2L, 2, 1, 1)));

        List<SysMenuService.MenuNode> tree = service.fullTree();

        assertEquals(List.of(2L, 7L, 8L), ids(tree));
        assertEquals(List.of(9L), ids(tree.get(0).children()), "孤儿自己的子树跟着一起提升");
    }

    @Test
    @SuppressWarnings("unchecked")
    void superAdminCandidateSetKeepsDisabledMenusSoTheirChildrenCanBePruned() {
        when(roleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("super_admin", "ops"));
        when(menuMapper.selectList(any())).thenReturn(List.of(
                menu(1L, 0L, 1, 1, 1),
                menu(2L, 1L, 1, 1, 0),
                menu(3L, 2L, 2, 1, 1)));

        List<SysMenuService.MenuNode> tree = service.userTree(1L);

        assertEquals(List.of(1L), ids(tree));
        assertEquals(List.of(), tree.get(0).children());
        verify(menuMapper, never()).selectMenusByUserId(anyLong());

        ArgumentCaptor<Wrapper<SysMenu>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(menuMapper).selectList(captor.capture());
        assertFalse(TestSupport.sql(captor.getValue()).contains("status"), "不能在 SQL 里滤掉停用菜单");
    }

    @Test
    @SuppressWarnings("unchecked")
    void otherUsersOnlySeeMenusBoundToTheirRoles() {
        when(roleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of("ops"));
        when(menuMapper.selectMenusByUserId(9L)).thenReturn(sampleMenus());

        assertEquals(List.of(1L), ids(service.userTree(9L)));

        verify(menuMapper, never()).selectList(any());
    }

    @Test
    void userWithoutRolesGetsAnEmptyTree() {
        when(roleMapper.selectRoleCodesByUserId(9L)).thenReturn(List.of());

        assertEquals(List.of(), service.userTree(9L));
    }

    // ────────────────────────── 创建 ──────────────────────────

    @Test
    void createDefaultsRootAndInserts() {
        SysMenu menu = menu(50L, null, 1, 1, 1);

        service.create(menu);

        assertEquals(0L, menu.getParentId());
        verify(menuMapper).insert(menu);
    }

    @Test
    void createRequiresAnExistingParent() {
        SysMenu menu = menu(50L, 99L, 3, 1, 1);
        when(menuMapper.selectById(99L)).thenReturn(null);

        assertEquals("menu.notFound", keyOf(() -> service.create(menu)));

        verify(menuMapper, never()).insert(any(SysMenu.class));
    }

    @Test
    void createAcceptsAValidParent() {
        when(menuMapper.selectById(1L)).thenReturn(menu(1L, 0L, 1, 1, 1));
        SysMenu menu = menu(50L, 1L, 2, 1, 1);

        service.create(menu);

        verify(menuMapper).insert(menu);
    }

    @Test
    void createRejectsUnknownMenuTypes() {
        for (Integer type : new Integer[]{null, 0, 4, -1}) {
            SysMenu menu = menu(50L, 0L, 1, 1, 1);
            menu.setMenuType(type);

            assertEquals("menu.badType", keyOf(() -> service.create(menu)), "menuType=" + type);
        }

        verify(menuMapper, never()).insert(any(SysMenu.class));
    }

    @Test
    void onlyPagesRequireARoutePath() {
        SysMenu page = menu(50L, 0L, 2, 1, 1);
        page.setPath("  ");
        assertEquals("menu.pathRequired", keyOf(() -> service.create(page)));

        SysMenu directory = menu(51L, 0L, 1, 1, 1);
        SysMenu button = menu(52L, 0L, 3, 1, 1);
        service.create(directory);
        service.create(button);

        verify(menuMapper).insert(directory);
        verify(menuMapper).insert(button);
    }

    @Test
    void createRejectsAParentInsideTheNewMenusOwnSubtree() {
        // 新建 id=2，却挂在 3 下面，而 3 的父级正是 2
        when(menuMapper.selectById(3L)).thenReturn(menu(3L, 2L, 2, 1, 1));
        SysMenu menu = menu(2L, 3L, 2, 1, 1);

        assertEquals("menu.parentInSubtree", keyOf(() -> service.create(menu)));

        verify(menuMapper, never()).insert(any(SysMenu.class));
    }

    // ────────────────────────── 编辑 ──────────────────────────

    @Test
    void updateRequiresAnExistingMenu() {
        when(menuMapper.selectById(9L)).thenReturn(null);

        assertEquals("menu.notFound", keyOf(() -> service.update(menu(9L, 0L, 2, 1, 1), 1L)));

        verify(menuMapper, never()).updateById(any(SysMenu.class));
    }

    @Test
    void aMenuCannotBeItsOwnParent() {
        when(menuMapper.selectById(2L)).thenReturn(menu(2L, 0L, 2, 1, 1));

        assertEquals("menu.selfParent", keyOf(() -> service.update(menu(2L, 2L, 2, 1, 1), 1L)));

        verify(privilegeGuard, never()).checkMenuPerms(any(), any());
        verify(menuMapper, never()).updateById(any(SysMenu.class));
    }

    @Test
    void updateRejectsAParentDeeperInsideTheMenusOwnSubtree() {
        // 把 1 挂到 3 下面，而 3 → 2 → 1：成环的菜单会从所有树里消失，只能改库恢复
        when(menuMapper.selectById(1L)).thenReturn(menu(1L, 0L, 1, 1, 1));
        when(menuMapper.selectById(3L)).thenReturn(menu(3L, 2L, 2, 1, 1));
        when(menuMapper.selectById(2L)).thenReturn(menu(2L, 1L, 2, 1, 1));

        assertEquals("menu.parentInSubtree", keyOf(() -> service.update(menu(1L, 3L, 1, 1, 1), 1L)));

        verify(menuMapper, never()).updateById(any(SysMenu.class));
    }

    @Test
    void updateIsVettedByThePrivilegeGuardAndThenSaved() {
        when(menuMapper.selectById(2L)).thenReturn(menu(2L, 0L, 2, 1, 1));
        SysMenu change = menu(2L, 0L, 2, 1, 1);
        change.setPerms("user:list");

        service.update(change, 9L);

        verify(privilegeGuard).checkMenuPerms("user:list", 9L);
        verify(menuMapper).updateById(change);
    }

    @Test
    void updateRejectedByThePrivilegeGuardIsNotSaved() {
        when(menuMapper.selectById(2L)).thenReturn(menu(2L, 0L, 2, 1, 1));
        doThrow(new BizException("不能设置自己没有的权限标识", "menu.permsBeyondOwn"))
                .when(privilegeGuard).checkMenuPerms("user:delete", 9L);
        SysMenu change = menu(2L, 0L, 2, 1, 1);
        change.setPerms("user:delete");

        assertEquals("menu.permsBeyondOwn", keyOf(() -> service.update(change, 9L)));

        verify(menuMapper, never()).updateById(any(SysMenu.class));
    }

    // ────────────────────────── liesUnder ──────────────────────────

    @Test
    void liesUnderWalksTheParentChainAndStopsAtMissingNodes() {
        when(menuMapper.selectById(4L)).thenReturn(menu(4L, 3L, 2, 1, 1));
        when(menuMapper.selectById(3L)).thenReturn(menu(3L, 2L, 2, 1, 1));

        assertTrue(service.liesUnder(4L, 2L), "孙辈");
        assertTrue(service.liesUnder(4L, 4L), "自身");
        assertTrue(service.liesUnder(4L, 3L), "直接子级");
        assertFalse(service.liesUnder(4L, 7L), "不在祖先链上");
        assertFalse(service.liesUnder(77L, 2L), "节点不存在");
        assertFalse(service.liesUnder(null, 2L), "新建菜单还没有 id");
        assertFalse(service.liesUnder(4L, null));
    }

    @Test
    void liesUnderTerminatesOnAnExistingCycle() {
        // 库里已经有环（2 → 3 → 2）：上溯必须停得下来
        when(menuMapper.selectById(2L)).thenReturn(menu(2L, 3L, 2, 1, 1));
        when(menuMapper.selectById(3L)).thenReturn(menu(3L, 2L, 2, 1, 1));

        assertFalse(service.liesUnder(2L, 9L));
        assertTrue(service.liesUnder(2L, 3L));
    }

    // ────────────────────────── 删除 ──────────────────────────

    @Test
    void deleteRequiresAnExistingLeafMenu() {
        when(menuMapper.selectById(9L)).thenReturn(null);
        assertEquals("menu.notFound", keyOf(() -> service.delete(9L)));

        when(menuMapper.selectById(1L)).thenReturn(menu(1L, 0L, 1, 1, 1));
        when(menuMapper.selectCount(any())).thenReturn(1L);
        assertEquals("menu.hasChildren", keyOf(() -> service.delete(1L)));

        verify(menuMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void deletingAMenuRemovesItFromEveryRole() {
        when(menuMapper.selectById(5L)).thenReturn(menu(5L, 0L, 3, 1, 1));
        when(menuMapper.selectCount(any())).thenReturn(0L);

        service.delete(5L);

        verify(menuMapper).deleteById(5L);
        ArgumentCaptor<Wrapper<SysRoleMenu>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(roleMenuMapper).delete(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("menu_id"));
        assertTrue(TestSupport.params(captor.getValue()).contains(5L));
    }
}
