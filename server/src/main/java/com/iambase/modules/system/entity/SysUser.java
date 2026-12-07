package com.iambase.modules.system.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class SysUser extends BaseEntity {

    private String username;

    @JsonIgnore
    private String passwordHash;

    private String nickname;

    private String email;

    private String phone;

    /** 1 启用 0 禁用 */
    private Integer status;

    /** 改密/踢人时 +1，使已签发 token 失效 */
    private Integer tokenVersion;

    /** 管理员发放的初始密码：1=登录后强制修改，本人改密后清除 */
    private Integer mustChangePwd;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
