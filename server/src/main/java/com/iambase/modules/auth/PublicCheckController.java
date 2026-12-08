package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.common.Messages;
import com.iambase.common.R;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.security.AccountGuard;
import com.iambase.security.Domain;
import com.iambase.security.PermissionService;
import com.iambase.security.TokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 供外部服务（agent 边车、第三方业务）使用的轻量校验接口。
 * 一般场景建议直接用 JWKS 公钥本地验签；不方便携带公钥时用本接口。
 */
@RestController
@RequestMapping("/api/permissions")
public class PublicCheckController {

    private final TokenService tokenService;
    private final PermissionService permissionService;
    private final AccountGuard accountGuard;
    private final Messages messages;

    public PublicCheckController(TokenService tokenService, PermissionService permissionService,
                                 AccountGuard accountGuard, Messages messages) {
        this.tokenService = tokenService;
        this.permissionService = permissionService;
        this.accountGuard = accountGuard;
        this.messages = messages;
    }

    public record CheckReq(@NotBlank @Size(max = 4096, message = "长度不正确") String token,
                          @Size(max = 128, message = "权限标识最长128字符") String permission) {}

    @PostMapping("/check")
    public R<Map<String, Object>> check(@Valid @RequestBody CheckReq req) {
        Map<String, Object> data = new HashMap<>();
        try {
            TokenService.AccessPrincipal principal =
                    tokenService.verifyAccessToken(req.token(), null);
            // 签名有效 ≠ 账号可用：禁用、删除、被改密踢出的账号，token 未过期也不算通过
            // （与 AuthInterceptor 同一套规则，业务方走哪个入口生效口径都一致）
            boolean allowed = true;
            if (principal.domain() == Domain.ADMIN) {
                SysUser user = accountGuard.requireActiveAdmin(principal.userId(), principal.ver());
                if (req.permission() != null && !req.permission().isBlank()) {
                    allowed = permissionService.has(user.getId(), req.permission());
                }
            } else if (principal.domain() == Domain.MEMBER
                    && req.permission() != null && !req.permission().isBlank()) {
                allowed = false; // 会员域没有 RBAC 权限点
            }
            if (principal.domain() == Domain.MEMBER) {
                accountGuard.requireActiveMember(principal.userId());
            }
            // 账号校验全部通过之后才填响应：失败时不残留 userId / domain
            data.put("valid", true);
            data.put("userId", principal.userId());
            data.put("domain", principal.domain().name().toLowerCase());
            data.put("allowed", allowed);
        } catch (BizException e) {
            data.put("valid", false);
            data.put("reason", messages.resolve(e));
        }
        return R.ok(data);
    }
}
