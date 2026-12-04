package com.iambase.modules.member.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 会员登录身份：一个会员可绑定多个身份（手机号/邮箱/微信）。
 * credential 为该身份的口令哈希；微信身份无口令。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("member_auth")
public class MemberAuth extends BaseEntity {

    private Long memberId;

    /** phone / email / wechat */
    private String identityType;

    /** 手机号 / 邮箱 / openid */
    private String identifier;

    @JsonIgnore
    private String credential;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
