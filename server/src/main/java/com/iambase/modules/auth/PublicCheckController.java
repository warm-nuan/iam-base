package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.common.R;
import com.iambase.security.Domain;
import com.iambase.security.PermissionService;
import com.iambase.security.TokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

    public PublicCheckController(TokenService tokenService, PermissionService permissionService) {
        this.tokenService = tokenService;
        this.permissionService = permissionService;
    }

    public record CheckReq(@NotBlank String token, String permission) {}

    @PostMapping("/check")
    public R<Map<String, Object>> check(@Valid @RequestBody CheckReq req) {
        Map<String, Object> data = new HashMap<>();
        try {
            TokenService.AccessPrincipal principal =
                    tokenService.verifyAccessToken(req.token(), null);
            boolean allowed = true;
            if (principal.domain() == Domain.ADMIN
                    && req.permission() != null && !req.permission().isBlank()) {
                allowed = permissionService.has(principal.userId(), req.permission());
            } else if (principal.domain() == Domain.MEMBER
                    && req.permission() != null && !req.permission().isBlank()) {
                allowed = false; // 会员域没有 RBAC 权限点
            }
            data.put("valid", true);
            data.put("userId", principal.userId());
            data.put("domain", principal.domain().name().toLowerCase());
            data.put("allowed", allowed);
        } catch (BizException e) {
            data.put("valid", false);
            data.put("reason", e.getMessage());
        }
        return R.ok(data);
    }
}
