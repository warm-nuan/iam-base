package com.iambase.security;

import com.iambase.common.BizException;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 账号可用性校验：AuthInterceptor 与 /api/permissions/check 共用，
 * 「签名有效」不等于「账号可用」——两个入口对禁用 / 删除 / 踢人的口径必须一致。
 */
@ExtendWith(MockitoExtension.class)
class AccountGuardTest {

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private MemberUserMapper memberUserMapper;

    private AccountGuard guard;

    @BeforeEach
    void setUp() {
        guard = new AccountGuard(sysUserMapper, memberUserMapper);
    }

    private static SysUser admin(Integer status, Integer tokenVersion) {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setUsername("ops");
        user.setStatus(status);
        user.setTokenVersion(tokenVersion);
        return user;
    }

    private static MemberUser member(Integer status) {
        MemberUser member = new MemberUser();
        member.setId(9L);
        member.setStatus(status);
        return member;
    }

    private static String rejectedKey(Runnable check) {
        BizException e = assertThrows(BizException.class, check::run);
        assertEquals(401, e.getCode(), "账号不可用一律 401，不泄露具体原因之外的细节");
        return e.getMsgKey();
    }

    @Test
    void activeAdminWithMatchingTokenVersionIsReturned() {
        SysUser user = admin(1, 3);
        when(sysUserMapper.selectById(2L)).thenReturn(user);

        assertSame(user, guard.requireActiveAdmin(2L, 3));
        verifyNoInteractions(memberUserMapper);
    }

    @Test
    void adminMustExist() {
        when(sysUserMapper.selectById(2L)).thenReturn(null);
        assertEquals("auth.userMissing", rejectedKey(() -> guard.requireActiveAdmin(2L, 0)));
    }

    @Test
    void adminMustBeEnabled() {
        when(sysUserMapper.selectById(2L)).thenReturn(admin(0, 0));
        assertEquals("auth.disabled", rejectedKey(() -> guard.requireActiveAdmin(2L, 0)));

        when(sysUserMapper.selectById(2L)).thenReturn(admin(null, 0));
        assertEquals("auth.disabled", rejectedKey(() -> guard.requireActiveAdmin(2L, 0)));
    }

    @Test
    void adminTokenVersionMustMatchExactly() {
        when(sysUserMapper.selectById(2L)).thenReturn(admin(1, 2));

        assertEquals("auth.sessionStale", rejectedKey(() -> guard.requireActiveAdmin(2L, 1)));
        assertEquals("auth.sessionStale", rejectedKey(() -> guard.requireActiveAdmin(2L, 3)));
        assertEquals("auth.sessionStale", rejectedKey(() -> guard.requireActiveAdmin(2L, null)));

        when(sysUserMapper.selectById(2L)).thenReturn(admin(1, null));
        assertEquals("auth.sessionStale", rejectedKey(() -> guard.requireActiveAdmin(2L, 0)));
    }

    @Test
    void adminChecksNeverFallThroughToTheMemberTable() {
        when(sysUserMapper.selectById(2L)).thenReturn(null);

        rejectedKey(() -> guard.requireActiveAdmin(2L, 0));

        // 两域的用户 id 是两套雪花序列：管理域 id 在 member_user 里查到行也不算数
        verifyNoInteractions(memberUserMapper);
    }

    @Test
    void activeMemberIsReturned() {
        MemberUser user = member(1);
        when(memberUserMapper.selectById(9L)).thenReturn(user);

        assertSame(user, guard.requireActiveMember(9L));
        verifyNoInteractions(sysUserMapper);
    }

    @Test
    void memberMustExistAndBeEnabled() {
        when(memberUserMapper.selectById(9L)).thenReturn(null);
        assertEquals("auth.memberUnavailable", rejectedKey(() -> guard.requireActiveMember(9L)));

        when(memberUserMapper.selectById(9L)).thenReturn(member(0));
        assertEquals("auth.memberUnavailable", rejectedKey(() -> guard.requireActiveMember(9L)));

        when(memberUserMapper.selectById(9L)).thenReturn(member(null));
        assertEquals("auth.memberUnavailable", rejectedKey(() -> guard.requireActiveMember(9L)));

        verifyNoInteractions(sysUserMapper);
    }
}
