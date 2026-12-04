package com.iambase.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.common.BizException;
import com.iambase.common.R;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * 认证 + 鉴权拦截器。
 *
 * 管理员域：每请求校验用户状态与 token_version（支持禁用立即生效 / 改密踢人），
 *           并加载权限点用于 @RequiresPermission 检查。管理后台流量小，两次查询可忽略。
 * 会员域：   无状态验签为主（业务方可只用公钥本地验签），基座自身接口额外做一次状态检查。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final TokenService tokenService;
    private final PermissionService permissionService;
    private final SysUserMapper sysUserMapper;
    private final MemberUserMapper memberUserMapper;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(TokenService tokenService,
                           PermissionService permissionService,
                           SysUserMapper sysUserMapper,
                           MemberUserMapper memberUserMapper,
                           ObjectMapper objectMapper) {
        this.tokenService = tokenService;
        this.permissionService = permissionService;
        this.sysUserMapper = sysUserMapper;
        this.memberUserMapper = memberUserMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        Domain domain = request.getRequestURI().startsWith("/api/admin") ? Domain.ADMIN : Domain.MEMBER;
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) {
            return deny(response, 401, "未登录");
        }

        TokenService.AccessPrincipal principal;
        try {
            principal = tokenService.verifyAccessToken(auth.substring(7), domain);
        } catch (BizException e) {
            return deny(response, 401, e.getMessage());
        }

        if (principal.domain() == Domain.ADMIN) {
            SysUser user = sysUserMapper.selectById(principal.userId());
            if (user == null) {
                return deny(response, 401, "用户不存在");
            }
            if (user.getStatus() == null || user.getStatus() != 1) {
                return deny(response, 401, "账号已被禁用");
            }
            if (principal.ver() == null || user.getTokenVersion() == null
                    || user.getTokenVersion() != principal.ver()) {
                return deny(response, 401, "登录状态已失效，请重新登录");
            }
            Set<String> perms = permissionService.permsOf(user.getId());
            AuthContext.set(new AuthContext.Principal(user.getId(), user.getUsername(), Domain.ADMIN, perms));

            RequiresPermission required = handlerMethod.getMethodAnnotation(RequiresPermission.class);
            if (required == null) {
                required = handlerMethod.getBeanType().getAnnotation(RequiresPermission.class);
            }
            if (required != null && !perms.contains("*") && !perms.contains(required.value())) {
                return deny(response, 403, "无权限: " + required.value());
            }
        } else {
            MemberUser member = memberUserMapper.selectById(principal.userId());
            if (member == null || member.getStatus() == null || member.getStatus() != 1) {
                return deny(response, 401, "账号不可用");
            }
            AuthContext.set(new AuthContext.Principal(member.getId(), member.getNickname(), Domain.MEMBER, Set.of()));
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        AuthContext.clear();
    }

    private boolean deny(HttpServletResponse response, int code, String msg) throws Exception {
        response.setStatus(code);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(R.fail(code, msg)));
        return false;
    }
}
