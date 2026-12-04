package com.iambase.modules.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 共享基础设施：两域共用的 refresh token 存储（只存哈希）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_refresh_token")
public class SysRefreshToken extends BaseEntity {

    private String tokenHash;

    /** admin / member */
    private String domain;

    private Long userId;

    private LocalDateTime expiresAt;

    private String createdIp;
}
