package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.Pages;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.system.entity.SysLoginLog;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysLoginLogMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.security.Builtin;
import com.iambase.security.Domain;
import com.iambase.security.LoginGuardService;
import com.iambase.security.PrivilegeGuard;
import com.iambase.security.TokenService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SysUserService {

    /** 内置超级管理员，禁止删除/禁用 */
    public static final long BUILTIN_ADMIN_ID = Builtin.ADMIN_ID;

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final TokenService tokenService;
    private final LoginGuardService loginGuard;
    private final PrivilegeGuard privilegeGuard;
    private final IamProperties props;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public SysUserService(SysUserMapper userMapper, SysUserRoleMapper userRoleMapper,
                          SysLoginLogMapper loginLogMapper, TokenService tokenService,
                          LoginGuardService loginGuard, PrivilegeGuard privilegeGuard,
                          IamProperties props) {
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.loginLogMapper = loginLogMapper;
        this.tokenService = tokenService;
        this.loginGuard = loginGuard;
        this.privilegeGuard = privilegeGuard;
        this.props = props;
    }

    public Page<SysUser> page(long page, long size, String keyword, Integer status) {
        return userMapper.selectPage(Pages.of(page, size),
                Wrappers.<SysUser>lambdaQuery()
                        .and(keyword != null && !keyword.isBlank(),
                                q -> q.like(SysUser::getUsername, keyword)
                                        .or().like(SysUser::getNickname, keyword))
                        .eq(status != null, SysUser::getStatus, status)
                        .orderByDesc(SysUser::getCreatedAt));
    }

    @Transactional
    public void create(String username, String password, String nickname,
                       String email, String phone, List<Long> roleIds, Long operatorId) {
        // 先过授权守卫再落库：新建账号同样是「给人分配角色」，只持 user:create 的人
        // 不能顺手给自己造一个 super_admin；守卫放在 insert 之前，不留半截用户
        privilegeGuard.checkUserRoles(null, roleIds, operatorId);
        Long count = userMapper.selectCount(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (count != null && count > 0) {
            throw new BizException("用户名已存在", "user.duplicateUsername");
        }
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setNickname(nickname == null ? username : nickname);
        user.setEmail(email == null ? "" : email);
        user.setPhone(phone == null ? "" : phone);
        user.setStatus(1);
        user.setTokenVersion(0);
        // 管理员定制的初始密码同样属于「发放」：首登强制修改
        user.setMustChangePwd(1);
        userMapper.insert(user);
        saveRoles(user.getId(), roleIds);
    }

    @Transactional
    public void update(Long id, String nickname, String email, String phone, Integer status,
                       Long operatorId) {
        SysUser user = requireUser(id);
        privilegeGuard.checkTargetUser(id, operatorId);
        if (status != null && status != 0 && status != 1) {
            throw new BizException("状态只能是 0（禁用）或 1（启用）", "user.badStatus");
        }
        if (id == BUILTIN_ADMIN_ID && status != null && status != 1) {
            throw new BizException("内置管理员不允许禁用", "user.builtinNoDisable");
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
    public void resetPassword(Long id, String password, Long operatorId) {
        SysUser user = requireUser(id);
        // 重置密码 = 接管账号：内置 admin 不可被重置，其余账号不得超出操作者自己的权限
        PrivilegeGuard.checkNotBuiltinReset(id);
        privilegeGuard.checkTargetUser(id, operatorId);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setTokenVersion(user.getTokenVersion() + 1);
        // 重置出的密码仍是管理员知情/发放的：重新武装强改标记
        user.setMustChangePwd(1);
        userMapper.updateById(user);
        tokenService.revokeAllRefreshTokens(Domain.ADMIN, id);
        // 重置密码视为找回账号：清空登录失败计数与锁定
        loginGuard.clear(LoginGuardService.adminKey(user.getUsername()));
    }

    @Transactional
    public void assignRoles(Long id, List<Long> roleIds, Long operatorId) {
        requireUser(id);
        // 目标校验与编辑 / 重置密码 / 删除同一口径：清空一个权限更高账号的角色同样是在动别人的访问能力
        privilegeGuard.checkTargetUser(id, operatorId);
        // super_admin 不可外派；非超管只能分配授权范围不超过自己的角色（防自我提权）
        privilegeGuard.checkUserRoles(id, roleIds, operatorId);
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
            throw new BizException("内置管理员不允许删除", "user.builtinNoDelete");
        }
        if (id.equals(currentUserId)) {
            throw new BizException("不能删除当前登录账号", "user.noDeleteSelf");
        }
        privilegeGuard.checkTargetUser(id, currentUserId);
        userMapper.deleteById(id);
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
        tokenService.revokeAllRefreshTokens(Domain.ADMIN, id);
    }

    /**
     * 管理员登录：锁定检查 → 滑块验证（连续失败达到阈值后）→ 密码校验。
     * 密码错误会累计失败次数并给出提示；达到上限锁定账号（默认 2 小时，到期自动解锁）。
     * 每次尝试（含验证码/锁定阶段被拦下的）都写入 sys_login_log，失败也保留用户名与 IP。
     */
    public SysUser login(String username, String password,
                         SlideCaptchaService.Attempt captcha, String ip, String userAgent) {
        try {
            SysUser user = loginChecked(username, password, captcha);
            loginLog(user.getId(), username, ip, userAgent, true, "");
            return user;
        } catch (BizException e) {
            // 被来源限制拒绝的请求不记：它本来就是被刷出来的，记了就没有上限
            if (!LoginGuardService.isSourceThrottled(e)) {
                loginLog(null, username, ip, userAgent, false, e.getMessage());
            }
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
            // 登录接口的 401 会被前端当成「会话过期」静默处理：禁用是业务拒绝，用 403 才能弹出提示
            throw new BizException(403, "账号已被禁用", "auth.disabled");
        }
        loginGuard.clear(guardKey);
        return user;
    }

    private void loginLog(Long userId, String username, String ip,
                          String userAgent, boolean success, String reason) {
        try {
            SysLoginLog log = new SysLoginLog();
            log.setUserId(userId);
            // 列宽 64：超长输入截断后照样落库，否则插入失败被吞、这次失败登录就没有记录
            log.setUsername(username == null ? "" : username.substring(0, Math.min(64, username.length())));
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

    // ────────────────────────── 个人信息自维护 ──────────────────────────

    /** 提交的明文是否为配置的默认密码（登录响应用，避免再跑一次 BCrypt）；策略关闭时恒为 false */
    public boolean isDefaultPassword(String raw) {
        String def = props.getLogin().getDefaultPassword();
        return def != null && !def.isBlank() && def.equals(raw);
    }

    /** 账号当前是否仍在使用默认密码（/me 每次实时计算，改密后自动消除） */
    public boolean isUsingDefaultPassword(SysUser user) {
        String def = props.getLogin().getDefaultPassword();
        return def != null && !def.isBlank()
                && passwordEncoder.matches(def, user.getPasswordHash());
    }

    /** 登录响应用：默认密码 或 管理员发放的初始密码未修改 */
    public boolean mustChangePassword(SysUser user, String rawPassword) {
        return isDefaultPassword(rawPassword) || isIssuedPassword(user);
    }

    /** /me 用（拿不到明文）：默认密码哈希比对 或 发放标记 */
    public boolean mustChangePassword(SysUser user) {
        return isUsingDefaultPassword(user) || isIssuedPassword(user);
    }

    private boolean isIssuedPassword(SysUser user) {
        return user.getMustChangePwd() != null && user.getMustChangePwd() == 1;
    }

    /** 本人维护个人信息：用户名 / 角色 / 状态不在此入口的可达范围 */
    @Transactional
    public void updateOwnProfile(Long userId, String nickname, String email, String phone) {
        SysUser user = requireUser(userId);
        if (nickname != null) user.setNickname(nickname);
        if (email != null) user.setEmail(email);
        if (phone != null) user.setPhone(phone);
        userMapper.updateById(user);
    }

    /**
     * 本人修改密码：先校验旧密码，且新密码不得与旧密码 / 默认密码相同（防止「改」回默认值绕过强改策略）。
     * 改密后 token_version + 1 并吊销全部 refresh token（踢掉其他会话），
     * 由控制器紧接着签发新 token 对，当前页面无感续期。
     */
    @Transactional
    public SysUser changeOwnPassword(Long userId, String oldPassword, String newPassword) {
        SysUser user = requireUser(userId);
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BizException("旧密码不正确", "user.oldPasswordWrong");
        }
        if (newPassword.equals(oldPassword)) {
            throw new BizException("新密码不能与旧密码相同", "user.sameAsOld");
        }
        if (isDefaultPassword(newPassword)) {
            throw new BizException("新密码不能与默认密码相同", "user.sameAsDefault");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        // 本人改密即视为接管密码：清除强制标记
        user.setMustChangePwd(0);
        userMapper.updateById(user);
        tokenService.revokeAllRefreshTokens(Domain.ADMIN, userId);
        loginGuard.clear(LoginGuardService.adminKey(user.getUsername()));
        return user;
    }

    public SysUser requireUser(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException("用户不存在", "user.notFound");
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
