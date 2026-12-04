package com.iambase.modules.member.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("member_login_log")
public class MemberLoginLog extends BaseEntity {

    private Long memberId;

    private String identityType;

    private String identifier;

    private String ip;

    private String userAgent;

    private Integer success;

    private String failReason;
}
