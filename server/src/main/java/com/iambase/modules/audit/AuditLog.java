package com.iambase.modules.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作审计：标注在 Controller 方法上，自动写入 sys_audit_log。
 * 入参中字段名含 password/token/secret/code 的值会被脱敏。
 * 某个字段在本接口里并不是凭据、需要如实记录时（例如角色编码 code），
 * 用 {@link #unmasked()} 按字段名放行——默认仍然脱敏。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AuditLog {

    String module();

    String action();

    /** 不脱敏的字段名（只对完全同名的字段生效，子串命中不算）。只放行确定不是凭据的字段 */
    String[] unmasked() default {};
}
