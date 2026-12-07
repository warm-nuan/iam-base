package com.iambase.modules.captcha;

import com.iambase.common.ApiCodes;
import com.iambase.common.BizException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 滑块拼图验证码：签发（图片 + 隐含答案）/ 校验（一次性消费）。
 * 背景有一个真实缺口与一个形状不符的干扰缺口；只有拼块形状匹配的真实缺口是答案。
 * 状态存内存（2 分钟有效），单实例语义；多实例部署时换 Redis 实现同一接口。
 */
@Service
public class SlideCaptchaService {

    /** 前端提交的验证结果：offset 为滑块拖动终点（画布 x 坐标，px） */
    public record Attempt(String captchaId, Integer offset, Long costMillis) {}

    /** 下发的验证图：background 带真/假两个缺口，slider 为真实缺口的拼块 */
    public record Challenge(String captchaId, String background, String slider, int sliderY) {}

    private static final long TTL_MS = 2 * 60 * 1000L;
    private static final int TOLERANCE_PX = 5;
    private static final long MIN_DRAG_MS = 80;
    private static final long MAX_DRAG_MS = 10 * 60 * 1000L;
    private static final int IP_WINDOW_MS = 60_000;
    private static final int IP_MAX_PER_WINDOW = 20;

    private record Entry(int targetX, long expireAt) {}

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> ipHits = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    /** 签发一道验证题（含 IP 频控：每 IP 每分钟最多 20 次） */
    public Challenge issue(String ip) {
        long now = System.currentTimeMillis();
        acquire(ip, now);
        if (store.size() > 256) {
            store.values().removeIf(e -> now > e.expireAt());
        }
        SlideCaptchaImages.Images images = SlideCaptchaImages.render(random);
        String captchaId = newId();
        store.put(captchaId, new Entry(images.targetX(), now + TTL_MS));
        return new Challenge(captchaId, images.background(), images.slider(), images.targetY());
    }

    /** 校验并销毁（一次性）。attempt 缺失 → 4001；不通过/过期 → 4002 */
    public void verify(Attempt attempt) {
        if (attempt == null || attempt.captchaId() == null || attempt.captchaId().isBlank()
                || attempt.offset() == null) {
            throw new BizException(ApiCodes.CAPTCHA_REQUIRED, "请拖动滑块完成图形验证", "captcha.required");
        }
        Entry entry = store.remove(attempt.captchaId());
        if (entry == null || System.currentTimeMillis() > entry.expireAt()) {
            throw new BizException(ApiCodes.CAPTCHA_INVALID, "滑块验证已过期，请重新完成", "captcha.expired");
        }
        Integer offset = attempt.offset();
        Long cost = attempt.costMillis();
        if (cost == null || cost < MIN_DRAG_MS || cost > MAX_DRAG_MS
                || Math.abs(offset - entry.targetX()) > TOLERANCE_PX) {
            throw new BizException(ApiCodes.CAPTCHA_INVALID, "滑块验证未通过，请重新拖动", "captcha.invalid");
        }
    }

    /** 测试辅助：读取答案位置 */
    int targetOf(String captchaId) {
        Entry entry = store.get(captchaId);
        return entry == null ? -1 : entry.targetX();
    }

    private void acquire(String ip, long now) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        Deque<Long> hits = ipHits.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() < now - IP_WINDOW_MS) {
                hits.pollFirst();
            }
            if (hits.size() >= IP_MAX_PER_WINDOW) {
                throw new BizException(429, "请求过于频繁，请稍后再试", "captcha.throttled");
            }
            hits.addLast(now);
        }
        if (ipHits.size() > 4096) {
            ipHits.entrySet().removeIf(en -> en.getValue().isEmpty()
                    || en.getValue().peekLast() < now - IP_WINDOW_MS);
        }
    }

    private String newId() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
