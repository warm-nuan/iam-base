package com.iambase.modules.member.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.Pages;
import com.iambase.common.BizException;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberLoginLog;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberAuthMapper;
import com.iambase.modules.member.mapper.MemberLoginLogMapper;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.TokenService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 管理后台的会员管理：查询 / 禁用 / 重置密码 / 解绑身份 / 登录日志。
 */
@Service
public class MemberMgmtService {

    private final MemberUserMapper memberUserMapper;
    private final MemberAuthMapper authMapper;
    private final MemberLoginLogMapper loginLogMapper;
    private final TokenService tokenService;
    private final LoginGuardService loginGuard;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MemberMgmtService(MemberUserMapper memberUserMapper,
                             MemberAuthMapper authMapper,
                             MemberLoginLogMapper loginLogMapper,
                             TokenService tokenService,
                             LoginGuardService loginGuard) {
        this.memberUserMapper = memberUserMapper;
        this.authMapper = authMapper;
        this.loginLogMapper = loginLogMapper;
        this.tokenService = tokenService;
        this.loginGuard = loginGuard;
    }

    public Page<MemberUser> page(long page, long size, String keyword,
                                 String phone, Integer status) {
        return memberUserMapper.selectPage(Pages.of(page, size),
                Wrappers.<MemberUser>lambdaQuery()
                        .and(keyword != null && !keyword.isBlank(),
                                q -> q.like(MemberUser::getNickname, keyword))
                        .eq(status != null, MemberUser::getStatus, status)
                        .exists(phone != null && !phone.isBlank(),
                                "select 1 from member_auth a where a.member_id = member_user.id"
                                        + " and a.identifier = {0}", phone)
                        .orderByDesc(MemberUser::getCreatedAt));
    }

    @Transactional
    public void updateStatus(Long id, Integer status) {
        MemberUser member = require(id);
        if (status != null && status != 0 && status != 1) {
            throw new BizException("状态只能是 0（禁用）或 1（正常）", "user.badStatus");
        }
        member.setStatus(status);
        memberUserMapper.updateById(member);
        if (status != null && status != 1) {
            tokenService.revokeAllRefreshTokens(Domain.MEMBER, id);
        }
    }

    @Transactional
    public void resetPassword(Long id, String password) {
        require(id);
        List<MemberAuth> auths = authMapper.selectList(
                Wrappers.<MemberAuth>lambdaQuery()
                        .eq(MemberAuth::getMemberId, id)
                        .in(MemberAuth::getIdentityType, List.of("phone", "email"))
                        .isNotNull(MemberAuth::getCredential));
        if (auths.isEmpty()) {
            throw new BizException("该会员没有密码登录方式（仅第三方身份登录）", "member.noPasswordIdentity");
        }
        // 重置密码多半是因为账号被盗：已有会话必须一起作废（否则攻击者的 refresh token
        // 还能续期到 30 天）。会员 access token 是无状态的，到期前仍有效（最长 12 小时）
        tokenService.revokeAllRefreshTokens(Domain.MEMBER, id);
        String hash = passwordEncoder.encode(password);
        auths.forEach(auth -> {
            auth.setCredential(hash);
            authMapper.updateById(auth);
            // 重置密码视为找回账号：清空该身份的登录失败计数与锁定
            loginGuard.clear(LoginGuardService.memberKey(auth.getIdentifier()));
        });
    }

    /** 解除会员全部登录身份的锁定并清空失败计数（管理端「解锁」按钮） */
    public void unlock(Long id) {
        require(id);
        authMapper.selectList(Wrappers.<MemberAuth>lambdaQuery()
                        .eq(MemberAuth::getMemberId, id))
                .forEach(auth -> loginGuard.clear(LoginGuardService.memberKey(auth.getIdentifier())));
    }

    public List<MemberAuth> authsOf(Long id) {
        require(id);
        return authMapper.selectList(
                Wrappers.<MemberAuth>lambdaQuery().eq(MemberAuth::getMemberId, id));
    }

    @Transactional
    public void unbindAuth(Long memberId, Long authId) {
        require(memberId);
        MemberAuth auth = authMapper.selectById(authId);
        if (auth == null || !auth.getMemberId().equals(memberId)) {
            throw new BizException("身份记录不存在", "member.identityMissing");
        }
        Long count = authMapper.selectCount(
                Wrappers.<MemberAuth>lambdaQuery().eq(MemberAuth::getMemberId, memberId));
        if (count != null && count <= 1) {
            throw new BizException("至少保留一种登录方式", "member.lastIdentity");
        }
        authMapper.deleteById(authId);
        // 解绑（如怀疑某条身份被冒用）同样意味着「请重新登录」
        tokenService.revokeAllRefreshTokens(Domain.MEMBER, memberId);
    }

    public Page<MemberLoginLog> loginLogs(Long memberId, long page, long size) {
        return loginLogMapper.selectPage(Pages.of(page, size),
                Wrappers.<MemberLoginLog>lambdaQuery()
                        .eq(MemberLoginLog::getMemberId, memberId)
                        .orderByDesc(MemberLoginLog::getCreatedAt));
    }

    private MemberUser require(Long id) {
        MemberUser member = memberUserMapper.selectById(id);
        if (member == null) {
            throw new BizException("会员不存在", "member.notFound");
        }
        return member;
    }
}
