package com.iambase.modules.captcha;

import com.iambase.common.ClientIps;
import com.iambase.common.R;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图形验证码接口。路径不在 /api/admin、/api/member 之下，
 * 不经过 AuthInterceptor，天然公开；登录保护与短信发送共用。
 */
@RestController
public class CaptchaController {

    private final SlideCaptchaService captchaService;

    public CaptchaController(SlideCaptchaService captchaService) {
        this.captchaService = captchaService;
    }

    @GetMapping("/api/captcha/slide")
    public R<SlideCaptchaService.Challenge> slide(HttpServletRequest request) {
        return R.ok(captchaService.issue(ClientIps.from(request)));
    }
}
