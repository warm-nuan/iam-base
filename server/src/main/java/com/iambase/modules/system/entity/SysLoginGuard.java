package com.iambase.modules.system.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 登录失败保护：按 guard_key（admin:用户名 / member:手机号等标识）记录连续密码错误次数与锁定截止时间。
 * 锁定到期后在下一次登录检查时惰性清除（自动解锁）。
 */
@Data
@TableName("sys_login_guard")
public class SysLoginGuard {

    @TableId(type = IdType.INPUT)
    private String guardKey;

    /** 连续密码错误次数；登录成功/解锁/重置密码时清零 */
    private Integer failCount;

    /** 锁定截止时间；NULL 表示未锁定 */
    private LocalDateTime lockedUntil;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
