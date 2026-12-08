package com.iambase.security;

import com.iambase.common.BizException;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberUserMapper;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.mapper.SysUserMapper;
import org.springframework.stereotype.Service;

/**
 * 账号可用性校验：token 验签通过只是「签名有效」，账号本身还必须存在、未禁用，
 * 且（管理域）token_version 未被改密/踢人推进。拦截器与 /api/permissions/check
 * 共用同一份规则——业务方走哪个入口，禁用与踢人的生效口径都一致。
 */
@Service
public class AccountGuard {

    private final SysUserMapper sysUserMapper;
    private final MemberUserMapper memberUserMapper;

    public AccountGuard(SysUserMapper sysUserMapper, MemberUserMapper memberUserMapper) {
        this.sysUserMapper = sysUserMapper;
        this.memberUserMapper = memberUserMapper;
    }

    /** 管理员域：账号存在、未禁用、token_version 与 token 一致，否则 401 */
    public SysUser requireActiveAdmin(long userId, Integer tokenVersion) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在", "auth.userMissing");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(401, "账号已被禁用", "auth.disabled");
        }
        if (tokenVersion == null || user.getTokenVersion() == null
                || user.getTokenVersion() != tokenVersion) {
            throw new BizException(401, "登录状态已失效，请重新登录", "auth.sessionStale");
        }
        return user;
    }

    /** 会员域：账号存在且未禁用，否则 401 */
    public MemberUser requireActiveMember(long userId) {
        MemberUser member = memberUserMapper.selectById(userId);
        if (member == null || member.getStatus() == null || member.getStatus() != 1) {
            throw new BizException(401, "账号不可用", "auth.memberUnavailable");
        }
        return member;
    }
}
