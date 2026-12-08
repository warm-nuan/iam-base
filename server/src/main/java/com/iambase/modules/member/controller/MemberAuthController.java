package com.iambase.modules.member.controller;

import com.iambase.common.BizException;
import com.iambase.common.ClientIps;
import com.iambase.common.R;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.service.MemberAuthService;
import com.iambase.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 会员域认证接口（C 端 App / 小程序 / agent 产品前端调用）。
 */
@RestController
@RequestMapping("/api/member/auth")
public class MemberAuthController {

    private final MemberAuthService authService;
    private final com.iambase.modules.member.sms.SmsCodeService smsCodeService;
    private final SlideCaptchaService captchaService;

    public MemberAuthController(MemberAuthService authService,
                                com.iambase.modules.member.sms.SmsCodeService smsCodeService,
                                SlideCaptchaService captchaService) {
        this.authService = authService;
        this.smsCodeService = smsCodeService;
        this.captchaService = captchaService;
    }

    /** 注册必须带短信验证码：先 POST /sms/send，再带 code 提交，证明手机号归属 */
    public record RegisterReq(@NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
                              String phone,
                              @NotBlank @Pattern(regexp = "^\\d{6}$", message = "验证码为6位数字")
                              String code,
                              @NotBlank @Size(min = 6, max = 32, message = "密码长度6-32位")
                              String password,
                              @Size(max = 64, message = "昵称最长64字符") String nickname) {}

    @PostMapping("/register")
    public R<MemberAuthService.MemberTokens> register(@Valid @RequestBody RegisterReq req,
                                                      HttpServletRequest request) {
        return R.ok(authService.register(req.phone(), req.code(), req.password(), req.nickname(),
                ClientIps.from(request), request.getHeader("User-Agent")));
    }

    /** captcha：必填。发送短信前必须先通过滑块验证（GET /api/captcha/slide 获取） */
    public record SmsSendReq(@NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
                             String phone,
                             SlideCaptchaService.Attempt captcha) {}

    @PostMapping("/sms/send")
    public R<Map<String, Object>> sendSms(@Valid @RequestBody SmsSendReq req) {
        // 先验证滑块再发短信，防止短信轰炸
        captchaService.verify(req.captcha());
        String code = smsCodeService.send(req.phone());
        // echo-code 开启时 code 非 null（仅本地联调）；生产恒为 null
        return R.ok(code == null ? Map.of() : Map.of("code", code));
    }

    public record SmsLoginReq(@NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
                              String phone,
                              @NotBlank @Pattern(regexp = "^\\d{6}$", message = "验证码为6位数字")
                              String code) {}

    @PostMapping("/login/sms")
    public R<MemberAuthService.MemberTokens> loginBySms(@Valid @RequestBody SmsLoginReq req,
                                                        HttpServletRequest request) {
        return R.ok(authService.loginSms(req.phone(), req.code(),
                ClientIps.from(request), request.getHeader("User-Agent")));
    }

    /** captcha：连续密码失败达到阈值后必填（错误码 4001 提示客户端弹出滑块） */
    public record PasswordLoginReq(
            @NotBlank @Size(max = 128, message = "账号最长128字符") String identifier,
            @NotBlank @Size(max = 72, message = "密码最长72字符") String password,
            SlideCaptchaService.Attempt captcha) {}

    @PostMapping("/login/password")
    public R<MemberAuthService.MemberTokens> loginByPassword(@Valid @RequestBody PasswordLoginReq req,
                                                             HttpServletRequest request) {
        return R.ok(authService.loginPassword(req.identifier(), req.password(),
                ClientIps.from(request), request.getHeader("User-Agent"), req.captcha()));
    }

    public record WechatLoginReq(@NotBlank String code) {}

    @PostMapping("/login/wechat")
    public R<MemberAuthService.MemberTokens> loginByWechat(@Valid @RequestBody WechatLoginReq req,
                                                           HttpServletRequest request) {
        return R.ok(authService.loginWechat(req.code(),
                ClientIps.from(request), request.getHeader("User-Agent")));
    }

    public record RefreshReq(@NotBlank @Size(max = 64, message = "长度不正确") String refreshToken) {}

    @PostMapping("/refresh")
    public R<MemberAuthService.MemberTokens> refresh(@Valid @RequestBody RefreshReq req) {
        return R.ok(authService.refresh(req.refreshToken()));
    }

    @PostMapping("/logout")
    public R<Void> logout(@RequestBody(required = false) RefreshReq req) {
        if (req != null) {
            authService.logout(req.refreshToken());
        }
        return R.ok();
    }

    public record MeResult(MemberUser member, List<MemberAuth> auths) {}

    @GetMapping("/me")
    public R<MeResult> me() {
        AuthContext.Principal principal = AuthContext.get();
        if (principal == null || principal.domain() != com.iambase.security.Domain.MEMBER) {
            throw new BizException(401, "未登录");
        }
        return R.ok(new MeResult(
                authService.requireMember(principal.userId()),
                authService.authsOf(principal.userId())));
    }
}
