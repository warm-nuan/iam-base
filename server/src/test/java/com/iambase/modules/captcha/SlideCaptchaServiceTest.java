package com.iambase.modules.captcha;

import com.iambase.common.ApiCodes;
import com.iambase.common.BizException;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideCaptchaServiceTest {

    private final SlideCaptchaService service = new SlideCaptchaService();

    @Test
    void issueProducesImagesAndAnswer() {
        SlideCaptchaService.Challenge c = service.issue("1.2.3.4");
        assertTrue(c.captchaId() != null && c.captchaId().length() >= 20);
        assertTrue(c.background().startsWith("data:image/png;base64,"));
        assertTrue(c.slider().startsWith("data:image/png;base64,"));
        assertTrue(c.sliderY() > 0);
        assertTrue(service.targetOf(c.captchaId()) > 0);
    }

    @Test
    void decoyNotchIsFarEnoughFromRealOne() {
        // 干扰缺口与真实缺口必须保持足够距离：机器轮廓检测得到两个候选，
        // 拖到干扰位置（距离 ≥ MIN_TX_GAP > 容差）必然失败
        for (int i = 0; i < 20; i++) {
            SlideCaptchaImages.Images img = SlideCaptchaImages.render(new SecureRandom());
            assertEquals(50, SlideCaptchaImages.PIECE_BOX);
            assertTrue(img.targetX() > 0 && img.decoyX() > 0);
            assertTrue(Math.abs(img.targetX() - img.decoyX()) >= SlideCaptchaImages.MIN_TX_GAP,
                    "真/假缺口距离不足: " + img.targetX() + " vs " + img.decoyX());
        }
    }

    @Test
    void verifyAcceptsExactTargetAndConsumesOnce() {
        SlideCaptchaService.Challenge c = service.issue("1.2.3.4");
        int target = service.targetOf(c.captchaId());
        service.verify(new SlideCaptchaService.Attempt(c.captchaId(), target, 500L));
        // 一次性：同一 captchaId 二次使用必失败
        BizException e = assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt(c.captchaId(), target, 500L)));
        assertEquals(ApiCodes.CAPTCHA_INVALID, e.getCode());
    }

    @Test
    void verifyToleranceBoundary() {
        SlideCaptchaService.Challenge c = service.issue("1.2.3.5");
        int target = service.targetOf(c.captchaId());
        service.verify(new SlideCaptchaService.Attempt(c.captchaId(), target + 5, 600L)); // 边界内通过

        SlideCaptchaService.Challenge c2 = service.issue("1.2.3.5");
        int target2 = service.targetOf(c2.captchaId());
        assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt(c2.captchaId(), target2 + 6, 600L)));
    }

    @Test
    void nullAttemptRequiresCaptcha() {
        BizException e = assertThrows(BizException.class, () -> service.verify(null));
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, e.getCode());
    }

    @Test
    void tooFastDragRejected() {
        SlideCaptchaService.Challenge c = service.issue("1.2.3.6");
        int target = service.targetOf(c.captchaId());
        BizException e = assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt(c.captchaId(), target, 10L)));
        assertEquals(ApiCodes.CAPTCHA_INVALID, e.getCode());
    }
}
