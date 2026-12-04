package com.iambase.modules.system.entity;

import com.iambase.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_audit_log")
public class SysAuditLog extends BaseEntity {

    private Long userId;

    private String username;

    private String module;

    private String action;

    private String detail;

    private String method;

    private String uri;

    private String ip;

    /** 1 成功 0 失败 */
    private Integer status;
}
