package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.BizException;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.TokenService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SysUserService {

    /** 内置超级管理员，禁止删除/禁用 */
    public static final long BUILTIN_ADMIN_ID = 1L;

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final TokenService tokenService;
    private final LoginGuardService loginGuard;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public SysUserService(SysUserMapper userMapper, SysUserRoleMapper userRoleMapper,
                          SysLoginLogMapper loginLogMapper, TokenService tokenService,
                          LoginGuardService loginGuard) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.loginLogMapper = loginLogMapper;
        this.tokenService = tokenService;
        this.loginGuard = loginGuard;
    }

    public Page<SysUser> page(long page, long size, String keyword, Integer status) {
        return userMapper.selectPage(Page.of(page, size),
                Wrappers.<SysUser>lambdaQuery()
                        .and(keyword != null && !keyword.isBlank(),
                                q -> q.like(SysUser::getUsername, keyword)
                                        .or().like(SysUser::getNickname, keyword))
                        .eq(status != null, SysUser::getStatus, status)
                        .orderByDesc(SysUser::getCreatedAt));
    }

    @Transactional
    public void create(String username, String password, String nickname,
                       String email, String phone, List<Long> roleIds) {
        Long count = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (count != null && count > 0) {
            throw new BizException("用户名已存在");
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setNickname(nickname == null ? username : nickname);
        user.setEmail(email == null ? "" : email);
        user.setPhone(phone == null ? "" : phone);
        user.setStatus(1);
        user.setTokenVersion(0);
        userMapper.insert(user);
        saveRoles(user.getId(), roleIds);
    }

    @Transactional
    public void update(Long id, String nickname, String email, String phone, Integer status) {
        SysUser user = requireUser(id);
        if (id == BUILTIN_ADMIN_ID && status != null && status != 1) {
            throw new BizException("内置管理员不允许禁用");
        }
        if (nickname != null) user.setNickname(nickname);
        if (email != null) user.setEmail(email);
        if (phone != null) user.setPhone(phone);
        if (status != null) user.setStatus(status);
        userMapper.updateById(user);
        if (status != null && status != 1) {
            tokenService.revokeAllRefreshTokens(Domain.ADMIN, id);
        }
    }

    @Transactional
    public void resetPassword(Long id, String password) {
        SysUser user = requireUser(id);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userMapper.updateById(user);
        tokenService.revokeAllRefreshTokens(Domain.ADMIN, id);
        // 重置密码视为找回账号：清空登录失败计数与锁定
        loginGuard.clear(LoginGuardService.adminKey(user.getUsername()));
    }

    @Transactional
    public void assignRoles(Long id, List<Long> roleIds) {
        requireUser(id);
        saveRoles(id, roleIds);
    }

    public List<Long> roleIdsOf(Long id) {
        return userRoleMapper.selectList(
                        Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id))
                .stream().map(SysUserRole::getRoleId).toList();
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        if (id == BUILTIN_ADMIN_ID) {
            throw new BizException("内置管理员不允许删除");
        }
        if (id.equals(currentUserId)) {
            throw new BizException("不能删除当前登录账号");
        }
        userMapper.deleteById(id);
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
        tokenService.revokeAllRefreshTokens(Domain.ADMIN, id);
    }

    /**
     * 管理员登录：锁定检查 → 滑块验证（连续失败达到阈值后）→ 密码校验。
     * 密码错误会累计失败次数并给出提示；达到上限锁定账号 24 小时（到期自动解锁）。
     * 每次尝试（含验证码/锁定阶段被拦下的）都写入 sys_login_log，失败也保留用户名与 IP。
     */
    public SysUser login(String username, String password,
                         SlideCaptchaService.Attempt captcha, String ip, String userAgent) {
        try {
            SysUser user = loginChecked(username, password, captcha);
            loginLog(user.getId(), username, ip, userAgent, true, "");
            return user;
        } catch (BizException e) {
            loginLog(null, username, ip, userAgent, false, e.getMessage());
            throw e;
        }
    }

    private SysUser loginChecked(String username, String password,
                                 SlideCaptchaService.Attempt captcha) {
        String guardKey = LoginGuardService.adminKey(username);
        loginGuard.checkAndVerifyCaptcha(guardKey, captcha);
        SysUser user = userMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw loginGuard.onPasswordFail(guardKey);
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException("账号已被禁用");
        }
        loginGuard.clear(guardKey);
        return user;
    }

    private void loginLog(Long userId, String username, String ip,
                          String userAgent, boolean success, String reason) {
        try {
            SysLoginLog log = new SysLoginLog();
            log.setUserId(userId);
            log.setUsername(username == null ? "" : username);
            log.setIp(ip == null ? "" : ip);
            log.setUserAgent(userAgent == null ? "" :
                    userAgent.substring(0, Math.min(255, userAgent.length())));
            log.setSuccess(success ? 1 : 0);
            log.setFailReason(reason == null ? "" :
                    reason.substring(0, Math.min(128, reason.length())));
            loginLogMapper.insert(log);
        } catch (Exception ignored) {
            // 日志写入失败不影响登录
        }
    }

    /** 解除登录锁定并清空失败计数（管理端「解锁」按钮） */
    public void unlock(Long id) {
        SysUser user = requireUser(id);
        loginGuard.clear(LoginGuardService.adminKey(user.getUsername()));
    }

    public SysUser requireUser(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException("用户不存在");
        }
        return user;
    }

    private void saveRoles(Long userId, List<Long> roleIds) {
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId));
        if (roleIds != null) {
            roleIds.forEach(roleId -> userRoleMapper.insert(new SysUserRole(userId, roleId)));
        }
    }
}
