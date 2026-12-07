package com.iambase.modules.member.sms;

import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 验证码：内存存储（5 分钟有效，60 秒发送间隔）。
 * 多实例部署或需要更严格风控时，替换为 Redis 实现。
 */
@Service
public class SmsCodeService {

    private record Entry(String code, long expireAt, long sentAt) {}

    private static final long TTL_MS = 5 * 60 * 1000L;
    private static final long RESEND_INTERVAL_MS = 60 * 1000L;

    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final SmsProvider smsProvider;
    private final IamProperties props;
    private final SecureRandom random = new SecureRandom();

    public SmsCodeService(SmsProvider smsProvider, IamProperties props) {
        this.smsProvider = smsProvider;
        this.props = props;
    }

    /** 发送验证码；dev 配置 echo-code=true 时返回明文验证码，否则返回 null */
    public String send(String phone) {
        long now = System.currentTimeMillis();
        Entry existing = store.get(phone);
        if (existing != null && now - existing.sentAt() < RESEND_INTERVAL_MS) {
            throw new BizException(429, "发送过于频繁，请稍后再试", "sms.throttled");
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        store.put(phone, new Entry(code, now + TTL_MS, now));
        smsProvider.send(phone, code);
        return props.getSms().isEchoCode() ? code : null;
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
