package com.iambase.modules.member.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberAuthMapper;
import com.iambase.modules.member.mapper.MemberLoginLogMapper;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.member.sms.SmsCodeService;
import com.iambase.modules.member.wechat.WeChatClient;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.TokenService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 会员域认证：注册 / 密码登录 / 短信登录 / 微信登录 / 刷新 / 登出。
 * 会员是扁平身份域——没有角色与菜单；VIP、等级等属于业务侧属性。
 */
@Service
public class MemberAuthService {

    public record MemberTokens(String accessToken, String refreshToken, MemberUser member) {}

    /** 会员域手机号是登录标识（短信下发对象）：大陆手机号 1[3-9] 开头 11 位，与管理端 Formats 的国内段一致 */
    static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MemberUserMapper memberUserMapper;
    private final MemberAuthMapper authMapper;
    private final MemberLoginLogMapper loginLogMapper;
    private final TokenService tokenService;
    private final SmsCodeService smsCodeService;
    private final WeChatClient weChatClient;
    private final IamProperties props;
    private final LoginGuardService loginGuard;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MemberAuthService(MemberUserMapper memberUserMapper,
                             MemberAuthMapper authMapper,
                             MemberLoginLogMapper loginLogMapper,
                             TokenService tokenService,
                             SmsCodeService smsCodeService,
                             WeChatClient weChatClient,
                             IamProperties props,
                             LoginGuardService loginGuard) {
        this.memberUserMapper = memberUserMapper;
        this.authMapper = authMapper;
        this.loginLogMapper = loginLogMapper;
        this.tokenService = tokenService;
        this.smsCodeService = smsCodeService;
        this.weChatClient = weChatClient;
        this.props = props;
        this.loginGuard = loginGuard;
    }

    // ────────────────────────── 注册 / 登录 ──────────────────────────

    /**
     * 手机号 + 密码注册。必须带短信验证码：注册即建立「这个手机号属于此人」的归属关系，
     * 不验证的话任何人都能用别人的手机号配自己的密码抢先注册——机主日后用短信登录
     * 会登进同一个会员，抢注者仍保有密码登录权限（典型的预劫持）。
     */
    @Transactional
    public MemberTokens register(String phone, String code, String password, String nickname,
                                 String ip, String userAgent) {
        if (!PHONE.matcher(phone).matches()) {
            throw new BizException("手机号格式不正确", "member.invalidPhone");
        }
        // 先验证归属，再查重 / 落库
        smsCodeService.verify(phone, code);
        if (findAuth("phone", phone) != null) {
            throw new BizException("该手机号已注册", "member.phoneRegistered");
        }
        MemberUser member = newMember(
                nickname == null || nickname.isBlank()
                        ? "用户" + randomSuffix() : nickname, ip);
        memberUserMapper.insert(member);
        MemberAuth auth = new MemberAuth();
        auth.setMemberId(member.getId());
        auth.setIdentityType("phone");
        auth.setIdentifier(phone);
        auth.setCredential(passwordEncoder.encode(password));
        authMapper.insert(auth);
        return issue(member, "phone", phone, ip, userAgent);
    }

    /**
     * 密码登录：锁定检查 → 滑块验证（连续失败达到阈值后）→ 密码校验。
     * 密码错误累计失败次数，达到上限锁定账号（默认 2 小时，到期自动解锁）。
     */
    public MemberTokens loginPassword(String identifier, String password,
                                      String ip, String userAgent,
                                      SlideCaptchaService.Attempt captcha) {
        String guardKey = LoginGuardService.memberKey(identifier);
        try {
            loginGuard.checkAndVerifyCaptcha(guardKey, captcha);
        } catch (BizException e) {
            // 被来源限制拒绝的请求不记登录日志（见 LoginGuardService）
            if (!LoginGuardService.isSourceThrottled(e)) {
                failLog("password", identifier, ip, userAgent, e.getMessage());
            }
            throw e;
        }
        List<MemberAuth> auths = authMapper.selectList(
                Wrappers.<MemberAuth>lambdaQuery()
                        .eq(MemberAuth::getIdentifier, identifier)
                        .in(MemberAuth::getIdentityType, List.of("phone", "email")));
        MemberAuth matched = null;
        for (MemberAuth auth : auths) {
            if (auth.getCredential() != null
                    && passwordEncoder.matches(password, auth.getCredential())) {
                matched = auth;
                break;
            }
        }
        if (matched == null) {
            BizException error = loginGuard.onPasswordFail(guardKey);
            failLog("password", identifier, ip, userAgent, error.getMessage());
            throw error;
        }
        loginGuard.clear(guardKey);
        return loginChecked(matched, "password", identifier, ip, userAgent);
    }

    public MemberTokens loginSms(String phone, String code, String ip, String userAgent) {
        smsCodeService.verify(phone, code);
        MemberAuth auth = findAuth("phone", phone);
        if (auth == null) {
            failLog("phone", phone, ip, userAgent, "该手机号未注册");
            throw new BizException("该手机号未注册", "member.phoneUnregistered");
        }
        // 短信验证成功即证明身份归属，顺带清空该手机号的密码失败计数
        loginGuard.clear(LoginGuardService.memberKey(phone));
        return loginChecked(auth, "phone", phone, ip, userAgent);
    }

    public MemberTokens loginWechat(String code, String ip, String userAgent) {
        WeChatClient.Session session = weChatClient.code2session(code);
        MemberAuth auth = findAuth("wechat", session.openid());
        if (auth == null) {
            if (!props.getWechat().isAutoRegister()) {
                failLog("wechat", session.openid(), ip, userAgent, "微信未绑定会员");
                throw new BizException("该微信未绑定会员账号", "member.wechatUnbound");
            }
            MemberUser member = newMember("微信用户" + randomSuffix(), ip);
            memberUserMapper.insert(member);
            auth = new MemberAuth();
            auth.setMemberId(member.getId());
            auth.setIdentityType("wechat");
            auth.setIdentifier(session.openid());
            authMapper.insert(auth);
            return issue(member, "wechat", session.openid(), ip, userAgent);
        }
        return loginChecked(auth, "wechat", session.openid(), ip, userAgent);
    }

    // ────────────────────────── token ──────────────────────────

    public MemberTokens refresh(String rawRefreshToken) {
        long memberId = tokenService.consumeRefreshToken(rawRefreshToken, Domain.MEMBER);
        MemberUser member = memberUserMapper.selectById(memberId);
        if (member == null || member.getStatus() == null || member.getStatus() != 1) {
            throw new BizException(401, "账号不可用", "auth.memberUnavailable");
        }
        return new MemberTokens(
                tokenService.issueAccessToken(Domain.MEMBER, member.getId(),
                        member.getNickname(), null),
                tokenService.issueRefreshToken(Domain.MEMBER, member.getId(), ""),
                member);
    }

    public void logout(String rawRefreshToken) {
        tokenService.revokeRefreshToken(rawRefreshToken);
    }

    public MemberUser requireMember(long id) {
        MemberUser member = memberUserMapper.selectById(id);
        if (member == null) {
            throw new BizException("会员不存在", "member.notFound");
        }
        return member;
    }

    public List<MemberAuth> authsOf(long memberId) {
        return authMapper.selectList(
                Wrappers.<MemberAuth>lambdaQuery().eq(MemberAuth::getMemberId, memberId));
    }

    // ────────────────────────── internal ──────────────────────────

    private MemberTokens loginChecked(MemberAuth auth, String identityType,
                                      String identifier, String ip, String userAgent) {
        MemberUser member = memberUserMapper.selectById(auth.getMemberId());
        if (member == null) {
            failLog(identityType, identifier, ip, userAgent, "会员不存在");
            // 与拦截器 / 其它登录失败一致：账号不可用一律 401（400 会被客户端当成普通的业务提示）
            throw new BizException(401, "账号不存在", "auth.userMissing");
        }
        if (member.getStatus() == null || member.getStatus() != 1) {
            failLog(identityType, identifier, ip, userAgent, "账号已被禁用");
            // 登录接口的 401 会被客户端当成「未登录 / 会话过期」：禁用是业务拒绝，用 403
            throw new BizException(403, "账号已被禁用", "auth.disabled");
        }
        return issue(member, identityType, identifier, ip, userAgent);
    }

    private MemberTokens issue(MemberUser member, String identityType,
                               String identifier, String ip, String userAgent) {
        String accessToken = tokenService.issueAccessToken(
                Domain.MEMBER, member.getId(), member.getNickname(), null);
        String refreshToken = tokenService.issueRefreshToken(Domain.MEMBER, member.getId(), ip);
        member.setLastLoginAt(LocalDateTime.now());
        memberUserMapper.updateById(member);
        loginLog(member.getId(), identityType, identifier, ip, userAgent, true, "");
        return new MemberTokens(accessToken, refreshToken, member);
    }

    private void failLog(String identityType, String identifier,
                         String ip, String userAgent, String reason) {
        loginLog(null, identityType, identifier, ip, userAgent, false, reason);
    }

    /** 登录记录：入参按列宽截断；写失败只丢日志，不能盖掉真正的登录结果 */
    private void loginLog(Long memberId, String identityType, String identifier,
                          String ip, String userAgent, boolean success, String reason) {
        try {
            MemberLoginLog log = new MemberLoginLog();
            log.setMemberId(memberId);
            log.setIdentityType(identityType);
            log.setIdentifier(cut(identifier, 128));
            log.setIp(ip == null ? "" : ip);
            log.setUserAgent(cut(userAgent, 255));
            log.setSuccess(success ? 1 : 0);
            log.setFailReason(cut(reason, 128));
            loginLogMapper.insert(log);
        } catch (Exception ignored) {
            // 日志写入失败不影响登录
        }
    }

    private static String cut(String value, int max) {
        return value == null ? "" : value.substring(0, Math.min(max, value.length()));
    }

    private MemberAuth findAuth(String identityType, String identifier) {
        return authMapper.selectOne(Wrappers.<MemberAuth>lambdaQuery()
                .eq(MemberAuth::getIdentityType, identityType)
                .eq(MemberAuth::getIdentifier, identifier));
    }

    private MemberUser newMember(String nickname, String ip) {
        MemberUser member = new MemberUser();
        member.setNickname(nickname);
        member.setAvatar("");
        member.setGender(0);
        member.setStatus(1);
        member.setRegisteredIp(ip == null ? "" : ip);
        return member;
    }

    private static String randomSuffix() {
        return String.valueOf(1000 + RANDOM.nextInt(9000));
    }
}
