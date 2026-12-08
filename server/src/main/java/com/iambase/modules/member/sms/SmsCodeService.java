package com.iambase.modules.member.sms;

import com.iambase.common.BizException;
import com.iambase.common.SlidingWindows;
import com.iambase.config.IamProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 验证码：内存存储（5 分钟有效，60 秒发送间隔，同一手机号 24 小时内最多 iam.sms.daily-limit 条）。
 * 多实例部署或需要更严格风控时，替换为 Redis 实现。
 */
@Service
public class SmsCodeService {

    private record Entry(String code, long expireAt) {}

    private static final long TTL_MS = 5 * 60 * 1000L;
    private static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
    /** 日上限按滚动 24 小时计 */
    private static final Duration DAY = Duration.ofHours(24);
    /** 验证码表超过这个条数就清一遍过期的（正常流量下用不到，防被刷大） */
    private static final int SWEEP_AT = 5_000;

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final SmsProvider smsProvider;
    private final IamProperties props;
    private final SlidingWindows windows;
    private final SecureRandom random = new SecureRandom();

    public SmsCodeService(SmsProvider smsProvider, IamProperties props) {
        this(smsProvider, props, new SlidingWindows());
    }

    @Autowired
    public SmsCodeService(SmsProvider smsProvider, IamProperties props, SlidingWindows windows) {
        this.smsProvider = smsProvider;
        this.props = props;
        this.windows = windows;
    }

    /**
     * 发送验证码；dev 配置 echo-code=true 时返回明文验证码，否则返回 null。
     * 两道闸：60 秒重发间隔之外还有手机号维度的日上限——只靠重发间隔的话，
     * 一个号码一天仍能被刷 1440 条（短信轰炸按条计费，且会骚扰机主）。
     */
    public String send(String phone) {
        int dailyLimit = props.getSms().getDailyLimit();
        if (windows.count(resendKey(phone), RESEND_INTERVAL) >= 1) {
            throw new BizException(429, "发送过于频繁，请稍后再试", "sms.throttled");
        }
        if (dailyLimit > 0 && windows.count(dailyKey(phone), DAY) >= dailyLimit) {
            throw new BizException(429, "该手机号今天的验证码发送次数已达上限，请明天再试", "sms.dailyLimit");
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        smsProvider.send(phone, code);
        // 发送成功才生效：通道抛异常时不留下「已存但没发出去」的验证码，也不占重发间隔和日额度
        long now = System.currentTimeMillis();
        store.put(phone, new Entry(code, now + TTL_MS));
        if (store.size() > SWEEP_AT) {
            store.values().removeIf(e -> now > e.expireAt());
        }
        windows.hit(resendKey(phone), RESEND_INTERVAL);
        if (dailyLimit > 0) {
            windows.hit(dailyKey(phone), DAY);
        }
        return props.getSms().isEchoCode() ? code : null;
    }

    private static String resendKey(String phone) {
        return "sms-interval:" + phone;
    }

    private static String dailyKey(String phone) {
        return "sms-daily:" + phone;
    }

    /** 校验并销毁验证码 */
    public void verify(String phone, String code) {
        Entry entry = store.remove(phone);
        if (entry == null
                || System.currentTimeMillis() > entry.expireAt()
                || !entry.code().equals(code)) {
            throw new BizException("验证码错误或已过期", "sms.codeInvalid");
        }
    }
}
