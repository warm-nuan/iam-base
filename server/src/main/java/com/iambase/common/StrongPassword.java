package com.iambase.common;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 管理域密码强度：8-32 位，且包含大写 / 小写 / 数字 / 符号中的至少三类。
 * 管理域所有密码入口统一使用（本人改密、管理员重置、创建用户）；
 * 会员域是 C 端场景，密码策略由业务方自行决定，基座不强制。
 */
@Documented
@Constraint(validatedBy = StrongPassword.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface StrongPassword {

    String message() default "密码需8-32位，且包含大写、小写、数字、符号中的至少三类";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<StrongPassword, String> {

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null) {
                // 是否必填由 @NotBlank 负责，这里只管强度
                return true;
            }
            if (value.length() < 8 || value.length() > 32) {
                return false;
            }
            int classes = 0;
            if (value.matches(".*[a-z].*")) classes++;
            if (value.matches(".*[A-Z].*")) classes++;
            if (value.matches(".*\\d.*")) classes++;
            if (value.matches(".*[^a-zA-Z0-9].*")) classes++;
            return classes >= 3;
        }
    }
}
