package com.iambase.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.common.ApiCodes;
import com.iambase.common.BizException;
import com.iambase.common.Messages;
import com.iambase.common.R;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.system.entity.SysUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

import java.util.Set;

/**
 * 认证 + 鉴权拦截器。
 *
 * 管理员域：每请求校验用户状态与 token_version（支持禁用立即生效 / 改密踢人），
 *           并加载权限点用于 @RequiresPermission 检查。管理后台流量小，查询开销可忽略。
 * 会员域：   无状态验签为主（业务方可只用公钥本地验签），基座自身接口额外做一次状态检查。
 *
 * 认证失败（验签、账号禁用 / 删除、token_version 失效）必须经 {@link #deny} 写 HTTP 401：
 * {@link AccountGuard} 是抛 BizException 的，这里要接住——漏出 preHandle 会落到
 * GlobalExceptionHandler，变成 HTTP 200 + code 401，破坏「认证失败 = HTTP 401/403」的约定。
 * 只接 BizException：数据源故障等 500 仍应向上抛。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    /** 管理员域接口的路由前缀；其余（/api/member/**）按会员域处理 */
    static final String ADMIN_PREFIX = "/api/admin";

    private final TokenService tokenService;
    private final PermissionService permissionService;
    private final AccountGuard accountGuard;
    private final ObjectMapper objectMapper;
    private final Messages messages;

    public AuthInterceptor(TokenService tokenService,
                           PermissionService permissionService,
                           AccountGuard accountGuard,
                           ObjectMapper objectMapper,
                           Messages messages) {
        this.tokenService = tokenService;
        this.permissionService = permissionService;
        this.accountGuard = accountGuard;
        this.objectMapper = objectMapper;
        this.messages = messages;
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

        // 线程池复用：上一请求若在 deny 路径上返回，afterCompletion 不会执行，先清一次
        AuthContext.clear();

        Domain domain = domainOf(request);
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) {
            return deny(response, new BizException(401, "未登录", "auth.unauthenticated"));
        }

        TokenService.AccessPrincipal principal;
        try {
            principal = tokenService.verifyAccessToken(auth.substring(7), domain);
        } catch (BizException e) {
            return deny(response, e);
        }

        if (principal.domain() == Domain.ADMIN) {
            SysUser user;
            try {
                user = accountGuard.requireActiveAdmin(principal.userId(), principal.ver());
            } catch (BizException e) {
                return deny(response, e);
            }
            Set<String> perms = permissionService.permsOf(user.getId());
            AuthContext.set(new AuthContext.Principal(user.getId(), user.getUsername(), Domain.ADMIN, perms));

            // 密码由他人发放且本人尚未修改：只放行改密流程需要的接口
            if (user.getMustChangePwd() != null && user.getMustChangePwd() == 1
                    && !handlerMethod.hasMethodAnnotation(PasswordChangeExempt.class)) {
                return deny(response, new BizException(ApiCodes.PASSWORD_CHANGE_REQUIRED,
                        "请先修改初始密码后再继续操作", "auth.passwordChangeDue"));
            }

            RequiresPermission required = handlerMethod.getMethodAnnotation(RequiresPermission.class);
            if (required == null) {
                required = handlerMethod.getBeanType().getAnnotation(RequiresPermission.class);
            }
            if (required != null && !perms.contains("*") && !perms.contains(required.value())) {
                return deny(response, new BizException(403, "无权限: " + required.value(),
                        "auth.noPermission", required.value()));
            }
        } else {
            MemberUser member;
            try {
                member = accountGuard.requireActiveMember(principal.userId());
            } catch (BizException e) {
                return deny(response, e);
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

    /**
     * 请求归属哪个身份域：取自 Spring 实际匹配到的路由模式（已解码、已剥离路径参数），
     * 与 handler 映射用的是同一份路径。不能拿原始 URI 的前缀来猜——
     * {@code /api/%61dmin/auth/me} 原文不以 /api/admin 开头，却照样命中管理端 handler。
     */
    static Domain domainOf(HttpServletRequest request) {
        Object matched = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String route = matched instanceof String pattern
                ? pattern
                : UrlPathHelper.getResolvedLookupPath(request);
        return route.startsWith(ADMIN_PREFIX) ? Domain.ADMIN : Domain.MEMBER;
    }

    /** 统一出口：带词条 key 的按请求语言输出（Accept-Language），否则中文兜底 */
    private boolean deny(HttpServletResponse response, BizException e) throws Exception {
        // preHandle 返回 false 时 Spring 不回调本拦截器的 afterCompletion，这里自己清
        AuthContext.clear();
        // HTTP 状态码只有三位：4003（强制改密）这类业务码不是合法状态码，直接写会让 Tomcat
        // 输出 "HTTP/1.1 4003" 这种客户端无法解析的状态行。非标准码一律按 403（拒绝访问）落
        int code = e.getCode();
        response.setStatus(code >= 400 && code <= 599 ? code : 403);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(
                R.fail(e.getCode(), messages.resolve(e))));
        return false;
    }
}
