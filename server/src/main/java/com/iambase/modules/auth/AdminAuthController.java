package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.common.ClientIps;
import com.iambase.common.R;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.service.SysMenuService;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import com.iambase.security.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员域认证：登录 / 刷新 / 登出 / 个人信息 / 动态菜单。
 */
@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthController {

    private final TokenService tokenService;
    private final SysUserService userService;
    private final SysMenuService menuService;

    public AdminAuthController(TokenService tokenService, SysUserService userService,
                               SysMenuService menuService) {
        this.tokenService = tokenService;
        this.userService = userService;
        this.menuService = menuService;
    }

    /** captcha：连续密码失败达到阈值后必填（错误码 4001 提示前端弹出滑块） */
    public record LoginReq(@NotBlank String username, @NotBlank String password,
                           SlideCaptchaService.Attempt captcha) {}
    public record RefreshReq(@NotBlank String refreshToken) {}
    public record TokenPair(String accessToken, String refreshToken) {}

    @PostMapping("/login")
    public R<TokenPair> login(@Valid @RequestBody LoginReq req, HttpServletRequest request) {
        // 登录事件记入 sys_login_log（见 SysUserService.login），不再走 @AuditLog 双写
        SysUser user = userService.login(req.username(), req.password(), req.captcha(),
                ClientIps.from(request), request.getHeader("User-Agent"));
        return R.ok(issue(user));
    }

    @PostMapping("/refresh")
    public R<TokenPair> refresh(@Valid @RequestBody RefreshReq req) {
        long userId = tokenService.consumeRefreshToken(req.refreshToken(), Domain.ADMIN);
        SysUser user = userService.requireUser(userId);
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(401, "账号已被禁用");
        }
        return R.ok(issue(user));
    }

    @PostMapping("/logout")
    public R<Void> logout(@RequestBody(required = false) RefreshReq req) {
        if (req != null) {
            tokenService.revokeRefreshToken(req.refreshToken());
        }
        return R.ok();
    }

    @GetMapping("/me")
    public R<Map<String, Object>> me() {
        AuthContext.Principal principal = AuthContext.get();
        SysUser user = userService.requireUser(principal.userId());
        Map<String, Object> data = new HashMap<>();
        data.put("id", user.getId());
        data.put("username", user.getUsername());
        data.put("nickname", user.getNickname());
        data.put("perms", principal.perms());
        return R.ok(data);
    }

    @GetMapping("/menus")
    public R<List<SysMenuService.MenuNode>> menus() {
        AuthContext.Principal principal = AuthContext.get();
        return R.ok(menuService.userTree(principal.userId()));
    }

    private TokenPair issue(SysUser user) {
        return new TokenPair(
                tokenService.issueAccessToken(Domain.ADMIN, user.getId(),
                        user.getUsername(), user.getTokenVersion()),
                tokenService.issueRefreshToken(Domain.ADMIN, user.getId(), ClientIps.current()));
    }
}
