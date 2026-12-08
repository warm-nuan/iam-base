package com.iambase.security;

/**
 * 受保护的内置对象：管理员域的账号与角色由业务代码引用，身份域的「谁是内置超管」
 * 属于安全规则而非用户数据，集中放在这里，避免服务层互相引用形成环。
 */
public final class Builtin {

    /** 内置超级管理员账号（种子数据固定 id=1）：不可删除、不可禁用 */
    public static final long ADMIN_ID = 1L;

    /** 跳过一切权限检查的角色编码：只属于内置 admin，不可分配给其他账号 */
    public static final String SUPER_ROLE = "super_admin";

    private Builtin() {}
}
