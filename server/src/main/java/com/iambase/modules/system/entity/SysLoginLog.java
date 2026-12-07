package com.iambase.modules.system.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_login_log")
public class SysLoginLog extends BaseEntity {

    private Long userId;

    private String username;

    private String ip;

    private String userAgent;

    /** 1 成功 0 失败 */
    private Integer success;

    private String failReason;
}
