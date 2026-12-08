package com.iambase.modules.auth;

import com.iambase.common.BizException;
import com.iambase.common.ClientIps;
import com.iambase.common.Formats;
import com.iambase.common.R;
import com.iambase.common.StrongPassword;
import com.iambase.modules.audit.AuditLog;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.service.SysMenuService;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.security.AuthContext;
import com.iambase.security.Domain;
import com.iambase.security.PasswordChangeExempt;
import com.iambase.security.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
    public record LoginReq(@NotBlank @Size(max = 64, message = "用户名最长64字符") String username,
                           @NotBlank @Size(max = 72, message = "密码最长72字符") String password,
                           SlideCaptchaService.Attempt captcha) {}
    public record RefreshReq(@NotBlank @Size(max = 64, message = "长度不正确") String refreshToken) {}
    public record TokenPair(String accessToken, String refreshToken) {}

    /** 登录仍使用默认密码时置 true，前端弹不可关闭的强制改密窗 */
    public record LoginResult(String accessToken, String refreshToken, boolean mustChangePassword) {}

    @PostMapping("/login")
    public R<LoginResult> login(@Valid @RequestBody LoginReq req, HttpServletRequest request) {
        // 登录事件记入 sys_login_log（见 SysUserService.login），不再走 @AuditLog 双写
        SysUser user = userService.login(req.username(), req.password(), req.captcha(),
                ClientIps.from(request), request.getHeader("User-Agent"));
        TokenPair tokens = issue(user);
        return R.ok(new LoginResult(tokens.accessToken(), tokens.refreshToken(),
                userService.mustChangePassword(user, req.password())));
    }

    @PostMapping("/refresh")
    public R<TokenPair> refresh(@Valid @RequestBody RefreshReq req) {
        long userId = tokenService.consumeRefreshToken(req.refreshToken(), Domain.ADMIN);
        SysUser user = userService.requireUser(userId);
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(401, "账号已被禁用", "auth.disabled");
        }
        return R.ok(issue(user));
    }

    @PostMapping("/logout")
    @PasswordChangeExempt
    public R<Void> logout(@RequestBody(required = false) RefreshReq req) {
        if (req != null) {
            tokenService.revokeRefreshToken(req.refreshToken());
        }
        return R.ok();
    }

    @GetMapping("/me")
    @PasswordChangeExempt
    public R<Map<String, Object>> me() {
        AuthContext.Principal principal = AuthContext.get();
        SysUser user = userService.requireUser(principal.userId());
        Map<String, Object> data = new HashMap<>();
        data.put("id", user.getId());
        data.put("username", user.getUsername());
        data.put("nickname", user.getNickname());
        data.put("email", user.getEmail());
        data.put("phone", user.getPhone());
        data.put("perms", principal.perms());
        data.put("mustChangePassword", userService.mustChangePassword(user));
        return R.ok(data);
    }

    @GetMapping("/menus")
    @PasswordChangeExempt
    public R<List<SysMenuService.MenuNode>> menus() {
        AuthContext.Principal principal = AuthContext.get();
        return R.ok(menuService.userTree(principal.userId()));
    }

    // ────────────────────────── 个人信息自维护 ──────────────────────────

    public record ProfileReq(@Size(max = 64, message = "昵称最长64字符") String nickname,
                             @Pattern(regexp = Formats.EMAIL, message = "邮箱格式不正确") String email,
                             @Pattern(regexp = Formats.PHONE, message = "手机号格式不正确") String phone) {}

    @PutMapping("/profile")
    @PasswordChangeExempt
    @AuditLog(module = "个人信息", action = "修改个人信息")
    public R<Void> updateProfile(@Valid @RequestBody ProfileReq req) {
        userService.updateOwnProfile(AuthContext.get().userId(),
                req.nickname(), req.email(), req.phone());
        return R.ok();
    }

    public record ChangePasswordReq(@NotBlank @Size(max = 72, message = "密码最长72字符") String oldPassword,
                                    @NotBlank @StrongPassword String newPassword) {}

    /** 改密成功即返回新 token 对：旧会话全部吊销的同时当前页面无感续期 */
    @PutMapping("/password")
    @PasswordChangeExempt
    @AuditLog(module = "个人信息", action = "修改密码")
    public R<TokenPair> changePassword(@Valid @RequestBody ChangePasswordReq req) {
        SysUser user = userService.changeOwnPassword(AuthContext.get().userId(),
                req.oldPassword(), req.newPassword());
        return R.ok(issue(user));
    }

    private TokenPair issue(SysUser user) {
        return new TokenPair(
                tokenService.issueAccessToken(Domain.ADMIN, user.getId(),
                        user.getUsername(), user.getTokenVersion()),
                tokenService.issueRefreshToken(Domain.ADMIN, user.getId(), ClientIps.current()));
    }
}
