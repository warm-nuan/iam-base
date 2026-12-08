package com.iambase.modules.captcha;

import com.iambase.testutil.ControllerTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/captcha/slide：登录保护与短信发送共用的滑块验证码接口 */
class CaptchaControllerTest {

    private final MockMvc mvc = ControllerTestSupport.mockMvc(new CaptchaController(new SlideCaptchaService()));

    @Test
    void issuesAChallengeWithBothImages() throws Exception {
        mvc.perform(get("/api/captcha/slide"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.captchaId").isNotEmpty())
                .andExpect(jsonPath("$.data.background").value(startsWith("data:image/png;base64,")))
                .andExpect(jsonPath("$.data.slider").value(startsWith("data:image/png;base64,")))
                .andExpect(jsonPath("$.data.sliderY").isNumber());
    }

    @Test
    void theAnswerIsNeverPartOfThePayload() throws Exception {
        // 答案（缺口横坐标）只存在服务端：响应里只有背景图、拼块和拼块的纵坐标
        mvc.perform(get("/api/captcha/slide"))
                .andExpect(jsonPath("$.data.targetX").doesNotExist())
                .andExpect(jsonPath("$.data.decoyX").doesNotExist());
    }

    @Test
    void challengesAreRateLimitedPerClientIp() throws Exception {
        SlideCaptchaService service = new SlideCaptchaService();
        MockMvc throttled = ControllerTestSupport.mockMvc(new CaptchaController(service));
        for (int i = 0; i < 20; i++) {
            throttled.perform(get("/api/captcha/slide")).andExpect(status().isOk());
        }

        throttled.perform(get("/api/captcha/slide"))
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.msg").value("请求过于频繁，请稍后再试"));
    }
}
