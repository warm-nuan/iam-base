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

    @Test
    void ipRateLimitKicksInAfterTwentyChallengesPerMinute() {
        for (int i = 0; i < 20; i++) {
            service.issue("203.0.113.9");
        }
        BizException e = assertThrows(BizException.class, () -> service.issue("203.0.113.9"));
        assertEquals(429, e.getCode());
        assertEquals("captcha.throttled", e.getMsgKey());
    }

    @Test
    void ipRateLimitIsPerIpAndSkipsUnknownIp() {
        for (int i = 0; i < 20; i++) {
            service.issue("198.51.100.1");
        }
        assertThrows(BizException.class, () -> service.issue("198.51.100.1"));

        // 另一个 IP 不受影响；取不到 IP 的请求不参与频控（不能因空值把所有人一起限住）
        assertTrue(service.issue("198.51.100.2").captchaId() != null);
        for (int i = 0; i < 25; i++) {
            assertTrue(service.issue(null).captchaId() != null);
            assertTrue(service.issue("").captchaId() != null);
        }
    }

    @Test
    void blankAttemptRequiresCaptcha() {
        BizException e = assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt("  ", 10, 500L)));
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, e.getCode());
        assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt("id", null, 500L)));
    }

    @Test
    void unknownOrExpiredChallengeIsRejectedAsInvalid() {
        // 从未签发过的 captchaId（或 TTL 已过的）按「已过期」处理，且不泄露区别
        BizException e = assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt("no-such-id", 10, 500L)));
        assertEquals(ApiCodes.CAPTCHA_INVALID, e.getCode());
        assertEquals("captcha.expired", e.getMsgKey());
    }

    @Test
    void dragOutsideHumanSpeedRangeIsRejected() {
        SlideCaptchaService.Challenge c = service.issue("1.2.3.7");
        int target = service.targetOf(c.captchaId());
        // 慢于 10 分钟同样不接受：题目早已过期之外，也可能是挂机脚本
        BizException e = assertThrows(BizException.class,
                () -> service.verify(new SlideCaptchaService.Attempt(c.captchaId(), target, 11 * 60 * 1000L)));
        assertEquals(ApiCodes.CAPTCHA_INVALID, e.getCode());
        assertEquals("captcha.invalid", e.getMsgKey());
    }

    @Test
    void challengeIdsAreUniqueAndUrlSafe() {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < 200; i++) {
            String id = service.issue(null).captchaId();
            assertTrue(id.matches("[A-Za-z0-9_-]+"), id);
            ids.add(id);
        }
        assertEquals(200, ids.size());
    }
}
