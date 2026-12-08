package com.iambase.modules.system.service;

import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.PrivilegeGuard;
import com.iambase.security.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 个人信息自维护：默认密码判定 + 本人改密的校验与副作用。
 */
@ExtendWith(MockitoExtension.class)
class SysUserServiceProfileTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysLoginLogMapper loginLogMapper;
    @Mock
    private TokenService tokenService;
    @Mock
    private LoginGuardService loginGuard;
    @Mock
    private PrivilegeGuard privilegeGuard;

    private final IamProperties props = new IamProperties();
    private SysUserService service;

    @BeforeEach
    void setUp() {
        service = new SysUserService(userMapper, userRoleMapper, loginLogMapper,
                tokenService, loginGuard, privilegeGuard, props);
    }

    private SysUser userWithPassword(String raw) {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setUsername("ops");
        user.setPasswordHash(ENCODER.encode(raw));
        user.setNickname("ops");
        user.setStatus(1);
        user.setTokenVersion(0);
        user.setMustChangePwd(0);
        return user;
    }

    @Test
    void defaultPasswordDetectedByHashAndByRaw() {
        assertTrue(service.isDefaultPassword("123456"));
        assertTrue(service.isUsingDefaultPassword(userWithPassword("123456")));
        assertFalse(service.isUsingDefaultPassword(userWithPassword("s3cret!")));
    }

    @Test
    void blankConfigDisablesPolicy() {
        props.getLogin().setDefaultPassword("");
        assertFalse(service.isDefaultPassword("123456"));
        assertFalse(service.isUsingDefaultPassword(userWithPassword("123456")));
    }

    @Test
    void changeOwnPasswordRejectsWrongOldPassword() {
        when(userMapper.selectById(2L)).thenReturn(userWithPassword("oldpass"));
        BizException e = assertThrows(BizException.class,
                () -> service.changeOwnPassword(2L, "wrong", "newpass1"));
        assertEquals("旧密码不正确", e.getMessage());
        verify(userMapper, never()).updateById(any(SysUser.class));
    }

    @Test
    void changeOwnPasswordRejectsSameAndDefaultNewPassword() {
        when(userMapper.selectById(2L)).thenReturn(userWithPassword("oldpass"));
        assertEquals("新密码不能与旧密码相同", assertThrows(BizException.class,
                () -> service.changeOwnPassword(2L, "oldpass", "oldpass")).getMessage());

        assertEquals("新密码不能与默认密码相同", assertThrows(BizException.class,
                () -> service.changeOwnPassword(2L, "oldpass", "123456")).getMessage());
        verify(userMapper, never()).updateById(any(SysUser.class));
    }

    @Test
    void changeOwnPasswordBumpsTokenVersionAndRevokesSessions() {
        SysUser user = userWithPassword("oldpass");
        when(userMapper.selectById(2L)).thenReturn(user);

        SysUser updated = service.changeOwnPassword(2L, "oldpass", "Newpass1!");

        assertEquals(1, updated.getTokenVersion());
        assertTrue(ENCODER.matches("Newpass1!", updated.getPasswordHash()));
        assertEquals(0, updated.getMustChangePwd());
        verify(userMapper).updateById(user);
        verify(tokenService).revokeAllRefreshTokens(Domain.ADMIN, 2L);
        verify(loginGuard).clear(LoginGuardService.adminKey("ops"));
        // 改密成功后不再被视为默认密码
        assertFalse(service.isUsingDefaultPassword(updated));
    }

    @Test
    void issuedPasswordFlagForcesChangeUntilSelfChange() {
        SysUser user = userWithPassword("Some#Strong1");
        user.setMustChangePwd(1);

        // 非默认密码但由管理员发放：登录与 /me 都要求强改
        assertTrue(service.mustChangePassword(user, "Some#Strong1"));
        assertTrue(service.mustChangePassword(user));

        when(userMapper.selectById(2L)).thenReturn(user);
        SysUser updated = service.changeOwnPassword(2L, "Some#Strong1", "Other#Str0ng");

        // 本人改密后标记清除
        assertFalse(service.mustChangePassword(updated, "Other#Str0ng"));
        assertFalse(service.mustChangePassword(updated));
    }

    @Test
    void resetPasswordReArmsIssuedFlag() {
        SysUser user = userWithPassword("Some#Strong1");
        when(userMapper.selectById(2L)).thenReturn(user);

        service.resetPassword(2L, "Temp#Pass1", 2L);

        assertEquals(1, user.getMustChangePwd());
        verify(userMapper).updateById(user);
        verify(tokenService).revokeAllRefreshTokens(Domain.ADMIN, 2L);
    }
}
