package com.iambase.modules.system.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.iambase.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_menu")
public class SysMenu extends BaseEntity {

    private Long parentId;

    private String name;

    /** 1 目录 2 菜单 3 按钮 */
    private Integer menuType;

    /** 前端路由地址，如 /system/user */
    private String path;

    /** 前端组件路径，如 system/user/index */
    private String component;

    /** 权限标识，如 user:list */
    private String perms;

    private String icon;

    private Integer sort;

    /** 1 显示 0 隐藏 */
    private Integer visible;

    private Integer status;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
