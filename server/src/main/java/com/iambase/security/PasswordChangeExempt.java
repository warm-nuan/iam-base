package com.iambase.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注「强制改密期间仍可访问」的管理员接口：账号带 must_change_pwd=1（密码由他人发放）时，
 * 其余管理端接口一律返回 4003（ApiCodes.PASSWORD_CHANGE_REQUIRED），直到本人改密。
 * 只用于改密流程自身需要的接口：个人信息、动态菜单、改密、登出。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface PasswordChangeExempt {
}
