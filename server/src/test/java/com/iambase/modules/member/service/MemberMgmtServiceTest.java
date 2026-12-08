package com.iambase.modules.member.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.BizException;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberAuthMapper;
import com.iambase.modules.member.mapper.MemberLoginLogMapper;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.TokenService;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 管理后台的会员管理：启停、重置密码、解绑、解锁 */
@ExtendWith(MockitoExtension.class)
class MemberMgmtServiceTest {

    private static final String PHONE = "13800000000";
    private static final String EMAIL = "m@example.com";
    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    @Mock
    private MemberUserMapper memberUserMapper;
    @Mock
    private MemberAuthMapper authMapper;
    @Mock
    private MemberLoginLogMapper loginLogMapper;
    @Mock
    private TokenService tokenService;
    @Mock
    private LoginGuardService loginGuard;

    private MemberMgmtService service;

    @BeforeEach
    void setUp() {
        service = new MemberMgmtService(memberUserMapper, authMapper, loginLogMapper, tokenService, loginGuard);
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    private static MemberUser member(long id, int status) {
        MemberUser member = new MemberUser();
        member.setId(id);
        member.setNickname("会员");
        member.setStatus(status);
        return member;
    }

    private static MemberAuth auth(long id, long memberId, String type, String identifier, String rawPassword) {
        MemberAuth auth = new MemberAuth();
        auth.setId(id);
        auth.setMemberId(memberId);
        auth.setIdentityType(type);
        auth.setIdentifier(identifier);
        auth.setCredential(rawPassword == null ? null : ENCODER.encode(rawPassword));
        return auth;
    }

    private void givenMember(int status) {
        when(memberUserMapper.selectById(10L)).thenReturn(member(10L, status));
    }

    // ────────────────────────── 启停 ──────────────────────────

    @Test
    void disablingAMemberRevokesAllTheirSessions() {
        MemberUser member = member(10L, 1);
        when(memberUserMapper.selectById(10L)).thenReturn(member);

        service.updateStatus(10L, 0);

        verify(memberUserMapper).updateById(member);
        assertEquals(0, member.getStatus());
        verify(tokenService).revokeAllRefreshTokens(Domain.MEMBER, 10L);
    }

    @Test
    void enablingAMemberKeepsExistingSessions() {
        MemberUser member = member(10L, 0);
        when(memberUserMapper.selectById(10L)).thenReturn(member);

        service.updateStatus(10L, 1);

        verify(memberUserMapper).updateById(member);
        assertEquals(1, member.getStatus());
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    void statusOutsideZeroAndOneIsRejected() {
        givenMember(1);

        assertEquals("user.badStatus", keyOf(() -> service.updateStatus(10L, 2)));

        verify(memberUserMapper, never()).updateById(any(MemberUser.class));
    }

    @Test
    void everyOperationNeedsAnExistingMember() {
        when(memberUserMapper.selectById(10L)).thenReturn(null);

        assertEquals("member.notFound", keyOf(() -> service.updateStatus(10L, 0)));
        assertEquals("member.notFound", keyOf(() -> service.resetPassword(10L, "pw123456")));
        assertEquals("member.notFound", keyOf(() -> service.unlock(10L)));
        assertEquals("member.notFound", keyOf(() -> service.authsOf(10L)));
        assertEquals("member.notFound", keyOf(() -> service.unbindAuth(10L, 5L)));

        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    // ────────────────────────── 重置密码 ──────────────────────────

    @Test
    void resetPasswordRewritesEveryPasswordIdentityAndKicksSessions() {
        givenMember(1);
        MemberAuth phone = auth(1L, 10L, "phone", PHONE, "old");
        MemberAuth email = auth(2L, 10L, "email", EMAIL, "old");
        when(authMapper.selectList(any())).thenReturn(List.of(phone, email));

        service.resetPassword(10L, "Newpw123");

        for (MemberAuth auth : List.of(phone, email)) {
            assertTrue(ENCODER.matches("Newpw123", auth.getCredential()));
            assertNotEquals("Newpw123", auth.getCredential());
        }
        // 重置多半是因为账号被盗：攻击者手里的 refresh token 必须一起作废
        verify(tokenService).revokeAllRefreshTokens(Domain.MEMBER, 10L);
        verify(loginGuard).clear("member:" + PHONE);
        verify(loginGuard).clear("member:" + EMAIL);
    }

    @Test
    void memberWithoutAPasswordIdentityCannotBeReset() {
        givenMember(1);
        when(authMapper.selectList(any())).thenReturn(List.of()); // 仅微信登录

        assertEquals("member.noPasswordIdentity", keyOf(() -> service.resetPassword(10L, "Newpw123")));

        verify(authMapper, never()).updateById(any(MemberAuth.class));
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    @SuppressWarnings("unchecked")
    void resetPasswordOnlyLoadsPasswordCapableIdentities() {
        givenMember(1);
        when(authMapper.selectList(any())).thenReturn(List.of());

        assertThrows(BizException.class, () -> service.resetPassword(10L, "Newpw123"));

        ArgumentCaptor<Wrapper<MemberAuth>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(authMapper).selectList(captor.capture());
        String sql = TestSupport.sql(captor.getValue());
        assertTrue(sql.contains("member_id =") && sql.contains("identity_type IN"), sql);
        assertTrue(sql.contains("credential IS NOT NULL"), sql);
        assertFalse(TestSupport.params(captor.getValue()).contains("wechat"));
    }

    // ────────────────────────── 解锁 / 身份 ──────────────────────────

    @Test
    void unlockClearsTheCounterOfEveryIdentity() {
        givenMember(1);
        when(authMapper.selectList(any())).thenReturn(List.of(
                auth(1L, 10L, "phone", PHONE, "x"),
                auth(2L, 10L, "email", EMAIL, "x"),
                auth(3L, 10L, "wechat", "openid-1", null)));

        service.unlock(10L);

        verify(loginGuard).clear("member:" + PHONE);
        verify(loginGuard).clear("member:" + EMAIL);
        verify(loginGuard).clear("member:openid-1");
    }

    @Test
    void authsOfReturnsTheMembersIdentities() {
        givenMember(1);
        List<MemberAuth> auths = List.of(auth(1L, 10L, "phone", PHONE, "x"));
        when(authMapper.selectList(any())).thenReturn(auths);

        assertEquals(auths, service.authsOf(10L));
    }

    @Test
    void unbindRejectsAnIdentityThatBelongsToSomeoneElse() {
        givenMember(1);
        when(authMapper.selectById(7L)).thenReturn(auth(7L, 99L, "wechat", "openid-9", null));

        assertEquals("member.identityMissing", keyOf(() -> service.unbindAuth(10L, 7L)));

        verify(authMapper, never()).deleteById(any(Long.class));
    }

    @Test
    void unbindRejectsAMissingIdentity() {
        givenMember(1);
        when(authMapper.selectById(7L)).thenReturn(null);

        assertEquals("member.identityMissing", keyOf(() -> service.unbindAuth(10L, 7L)));
    }

    @Test
    void theLastLoginIdentityCannotBeUnbound() {
        givenMember(1);
        when(authMapper.selectById(7L)).thenReturn(auth(7L, 10L, "wechat", "openid-1", null));
        when(authMapper.selectCount(any())).thenReturn(1L);

        assertEquals("member.lastIdentity", keyOf(() -> service.unbindAuth(10L, 7L)));

        verify(authMapper, never()).deleteById(any(Long.class));
        verify(tokenService, never()).revokeAllRefreshTokens(any(), anyLong());
    }

    @Test
    void unbindingAnIdentityForcesANewLogin() {
        givenMember(1);
        when(authMapper.selectById(7L)).thenReturn(auth(7L, 10L, "wechat", "openid-1", null));
        when(authMapper.selectCount(any())).thenReturn(2L);

        service.unbindAuth(10L, 7L);

        verify(authMapper).deleteById(7L);
        verify(tokenService).revokeAllRefreshTokens(Domain.MEMBER, 10L);
    }

    // ────────────────────────── 列表 ──────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void pageFiltersByNicknamePhoneAndStatusWithinTheSizeCap() {
        Page<MemberUser> result = new Page<>();
        when(memberUserMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.page(0, 5000, "小明", PHONE, 1));

        ArgumentCaptor<Page<MemberUser>> page = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<Wrapper<MemberUser>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(memberUserMapper).selectPage(page.capture(), query.capture());
        assertEquals(1, page.getValue().getCurrent());
        assertEquals(200, page.getValue().getSize());
        String sql = TestSupport.sql(query.getValue());
        assertTrue(sql.contains("nickname LIKE") && sql.contains("status ="), sql);
        assertTrue(sql.contains("member_auth"), "按手机号筛选要落到 member_auth");
        assertTrue(TestSupport.params(query.getValue()).contains("%小明%"));
        assertTrue(TestSupport.params(query.getValue()).contains(PHONE), "手机号必须作为参数绑定，不能拼进 SQL");
        assertTrue(TestSupport.params(query.getValue()).contains(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginLogsAreScopedToTheMember() {
        Page<MemberLoginLog> result = new Page<>();
        when(loginLogMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.loginLogs(10L, 3, 20));

        ArgumentCaptor<Wrapper<MemberLoginLog>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(loginLogMapper).selectPage(any(), query.capture());
        assertTrue(TestSupport.sql(query.getValue()).contains("member_id"));
        assertTrue(TestSupport.params(query.getValue()).contains(10L));
    }
}
