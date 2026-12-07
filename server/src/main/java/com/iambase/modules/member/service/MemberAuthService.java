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

    private static final Pattern PHONE = Pattern.compile("^1\\d{10}$");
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

    public MemberTokens register(String phone, String password, String nickname,
                                 String ip, String userAgent) {
        if (!PHONE.matcher(phone).matches()) {
            throw new BizException("手机号格式不正确", "member.invalidPhone");
        }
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
     * 密码错误累计失败次数，达到上限锁定 24 小时（到期自动解锁）。
     */
    public MemberTokens loginPassword(String identifier, String password,
                                      String ip, String userAgent,
                                      SlideCaptchaService.Attempt captcha) {
        String guardKey = LoginGuardService.memberKey(identifier);
        loginGuard.checkAndVerifyCaptcha(guardKey, captcha);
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
            throw new BizException("账号不存在", "auth.userMissing");
        }
        if (member.getStatus() == null || member.getStatus() != 1) {
            failLog(identityType, identifier, ip, userAgent, "账号已被禁用");
            throw new BizException("账号已被禁用", "auth.disabled");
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

    private void loginLog(Long memberId, String identityType, String identifier,
                          String ip, String userAgent, boolean success, String reason) {
        MemberLoginLog log = new MemberLoginLog();
        log.setMemberId(memberId);
        log.setIdentityType(identityType);
        log.setIdentifier(identifier);
        log.setIp(ip == null ? "" : ip);
        log.setUserAgent(userAgent == null ? "" :
                userAgent.substring(0, Math.min(255, userAgent.length())));
        log.setSuccess(success ? 1 : 0);
        log.setFailReason(reason);
        loginLogMapper.insert(log);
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
