package com.iambase.security;

/**
 * 身份域。admin 与 member 使用不同的签名密钥（kid），
 * token 跨域使用时签名验证直接失败——隔离靠密码学，不靠代码自觉。
 */
public enum Domain {

    ADMIN("iam-admin"),
    MEMBER("iam-member");

    private final String kid;

    Domain(String kid) {
        this.kid = kid;
    }

    public String getKid() {
        return kid;
    }

    public static Domain fromKid(String kid) {
        for (Domain d : values()) {
            if (d.kid.equals(kid)) {
                return d;
            }
        }
        return null;
    }
}
