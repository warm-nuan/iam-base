package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.security.AccountGuard;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import com.iambase.security.PermissionService;
import com.iambase.security.TokenService;
import com.iambase.testutil.ControllerTestSupport;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /api/permissions/check：供外部服务（agent 边车、业务系统）使用的轻量校验接口。
 * 签名有效不等于账号可用；会员域没有 RBAC 权限点。
 */
@ExtendWith(MockitoExtension.class)
class PublicCheckControllerTest {

    private static final String URL = "/api/permissions/check";
    private static final String TOKEN = "header.payload.sig";

    @Mock
    private TokenService tokenService;
    @Mock
    private PermissionService permissionService;
    @Mock
    private AccountGuard accountGuard;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = ControllerTestSupport.mockMvc(
                new PublicCheckController(tokenService, permissionService, accountGuard, TestSupport.messages()));
    }

    @AfterEach
    void cleanUp() {
        AuthContext.clear();
    }

    private static SysUser admin(int tokenVersion) {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setUsername("ops");
        user.setStatus(1);
        user.setTokenVersion(tokenVersion);
        return user;
    }

    private static MemberUser member() {
        MemberUser member = new MemberUser();
        member.setId(9L);
        member.setStatus(1);
        return member;
    }

    private static TokenService.AccessPrincipal principal(Domain domain, Integer version) {
        return new TokenService.AccessPrincipal(domain == Domain.ADMIN ? 2L : 9L, domain, version);
    }

    private static String checkBody(String permission) {
        return permission == null
                ? "{\"token\":\"" + TOKEN + "\"}"
                : "{\"token\":\"" + TOKEN + "\",\"permission\":\"" + permission + "\"}";
    }

    @Test
    void adminTokenIsAllowedWhenTheAccountHoldsThePermission() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.ADMIN, 3));
        when(accountGuard.requireActiveAdmin(2L, 3)).thenReturn(admin(3));
        when(permissionService.has(2L, "user:delete")).thenReturn(true);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody("user:delete")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.allowed").value(true))
                .andExpect(jsonPath("$.data.domain").value("admin"))
                .andExpect(jsonPath("$.data.userId").value("2")) // Long 按约定输出为字符串
                .andExpect(jsonPath("$.data.reason").doesNotExist());
    }

    @Test
    void adminTokenIsRefusedThePermissionItLacks() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.ADMIN, 3));
        when(accountGuard.requireActiveAdmin(2L, 3)).thenReturn(admin(3));
        when(permissionService.has(2L, "user:delete")).thenReturn(false);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody("user:delete")))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.allowed").value(false));
    }

    @Test
    void adminTokenWithoutAPermissionOnlyChecksTheSignatureAndAccount() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.ADMIN, 3));
        when(accountGuard.requireActiveAdmin(2L, 3)).thenReturn(admin(3));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody("  ")))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.allowed").value(true));

        verify(permissionService, never()).has(anyLong(), any());
    }

    @Test
    void aValidSignatureIsNotEnoughForADisabledDeletedOrKickedAccount() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.ADMIN, 0));
        when(accountGuard.requireActiveAdmin(2L, 0))
                .thenThrow(new BizException(401, "账号已被禁用", "auth.disabled"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody(null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.reason").value("账号已被禁用"))
                // 账号校验失败后不残留 userId / domain
                .andExpect(jsonPath("$.data.userId").doesNotExist())
                .andExpect(jsonPath("$.data.domain").doesNotExist());
    }

    @Test
    void memberTokensNeverCarryRbacPermissions() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.MEMBER, null));
        when(accountGuard.requireActiveMember(9L)).thenReturn(member());

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody("user:delete")))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.allowed").value(false))
                .andExpect(jsonPath("$.data.domain").value("member"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody(null)))
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.allowed").value(true));

        verify(permissionService, never()).has(anyLong(), any());
        verify(accountGuard, never()).requireActiveAdmin(anyLong(), any());
    }

    @Test
    void anUnavailableMemberIsInvalid() throws Exception {
        when(tokenService.verifyAccessToken(TOKEN, null)).thenReturn(principal(Domain.MEMBER, null));
        when(accountGuard.requireActiveMember(9L))
                .thenThrow(new BizException(401, "账号不可用", "auth.memberUnavailable"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(checkBody(null)))
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.reason").value("账号不可用"))
                .andExpect(jsonPath("$.data.userId").doesNotExist());
    }

    @Test
    void invalidTokensAreReportedAsDataNotAsAnError() throws Exception {
        // 校验接口本身是成功的（code 0）：验签失败体现在 data.valid，原因按请求语言解析
        when(tokenService.verifyAccessToken("bad", null))
                .thenThrow(new BizException(401, "token 签名校验失败", "token.badSignature"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("Accept-Language", "zh-CN")
                        .content("{\"token\":\"bad\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.reason").value("token 签名校验失败"))
                .andExpect(jsonPath("$.data.allowed").doesNotExist());

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("Accept-Language", "en")
                        .content("{\"token\":\"bad\"}"))
                .andExpect(jsonPath("$.data.reason").value("Token signature verification failed"));
    }

    @Test
    void requestFieldsAreBounded() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permission\":\"user:list\"}"))
                .andExpect(jsonPath("$.code").value(400));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + "x".repeat(4097) + "\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("token 长度不正确"));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + TOKEN + "\",\"permission\":\"" + "x".repeat(129) + "\"}"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("permission 权限标识最长128字符"));

        verify(tokenService, never()).verifyAccessToken(any(), any());
    }

    @Test
    void anUnreadableBodyIsABadRequest() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.msg").value("请求体格式错误"));
    }
}
