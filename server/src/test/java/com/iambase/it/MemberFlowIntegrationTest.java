package com.iambase.it;

import com.iambase.common.ApiCodes;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 会员域端到端：短信验证码 → 注册 → 密码 / 短信登录 → 刷新 / 登出 → 管理端干预（重置密码 / 解绑 / 禁用）。
 * 验证码与发送频控存在内存里，不随事务回滚：每个用例用自己的手机号，避免撞上「60 秒发送间隔」。
 */
@Transactional
class MemberFlowIntegrationTest extends ApiIntegrationTest {

    private static final String CAPTCHA_IP = "it-member";
    private static final String PASSWORD = "M#Pass123";

    /** 走完整流程拿一个已发出的验证码（测试 profile 开了回显） */
    private String smsCodeFor(String phone) throws Exception {
        Result sent = post("/api/member/auth/sms/send", bodyOf("phone", phone, "captcha", solvedCaptcha(CAPTCHA_IP)));
        assertEquals(0, sent.code(), sent.msg());
        assertTrue(sent.text("code").matches("\\d{6}"), "iam.sms.echo-code 仅在测试 profile 开启: " + sent.body());
        return sent.text("code");
    }

    @Test
    void smsIsSentOnlyAfterTheCaptchaPasses() throws Exception {
        String phone = "13900002001";

        Result noCaptcha = post("/api/member/auth/sms/send", bodyOf("phone", phone));
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, noCaptcha.code());

        Result badCaptcha = post("/api/member/auth/sms/send", bodyOf("phone", phone,
                "captcha", bodyOf("captchaId", "no-such-challenge", "offset", 10, "costMillis", 400L)));
        assertEquals(ApiCodes.CAPTCHA_INVALID, badCaptcha.code());

        // 前两次都没发短信：否则这里会被 60 秒发送间隔拦下（429）
        smsCodeFor(phone);

        Result throttled = post("/api/member/auth/sms/send", bodyOf("phone", phone, "captcha", solvedCaptcha(CAPTCHA_IP)));
        assertEquals(429, throttled.code(), "同一手机号 60 秒内不能重复发送");
    }

    @Test
    void registerRequiresAValidSmsCode() throws Exception {
        String phone = "13900002002";
        String code = smsCodeFor(phone);

        Result wrong = post("/api/member/auth/register",
                bodyOf("phone", phone, "code", "000000".equals(code) ? "111111" : "000000",
                        "password", PASSWORD, "nickname", "被拒"));
        assertEquals("验证码错误或已过期", wrong.msg());

        // 验证码已被那次错误尝试烧掉：拿着真码再来也不行
        Result burned = post("/api/member/auth/register",
                bodyOf("phone", phone, "code", code, "password", PASSWORD));
        assertEquals("验证码错误或已过期", burned.msg());
        assertEquals(0, oneLong("select count(*) from member_auth where identifier = ?", phone));
    }

    @Test
    void memberLifecycle() throws Exception {
        String phone = "13900002003";
        String code = smsCodeFor(phone);

        Result register = post("/api/member/auth/register",
                bodyOf("phone", phone, "code", code, "password", PASSWORD, "nickname", "小明"));
        assertEquals(0, register.code(), register.msg());
        String token = register.text("accessToken");
        assertFalse(token.isBlank());

        Result me = get("/api/member/auth/me", token);
        assertEquals(0, me.code(), me.msg());
        assertEquals("小明", me.data().path("member").path("nickname").asText());
        assertEquals("phone", me.data().path("auths").get(0).path("identityType").asText());
        assertTrue(me.data().path("auths").get(0).get("credential") == null, "口令哈希不随接口下发");

        // 管理域 token 进不了会员域，会员 token 也进不了管理域
        assertEquals(401, get("/api/member/auth/me", login("admin", SEED_PASSWORD, null).text("accessToken")).httpStatus());
        assertEquals(401, get("/api/admin/users", token).httpStatus());
        Result check = post("/api/permissions/check", bodyOf("token", token, "permission", "user:list"), null);
        assertEquals(true, check.data().path("valid").asBoolean());
        assertEquals(false, check.data().path("allowed").asBoolean(), "会员域没有 RBAC 权限点");

        // 密码登录：错一次之后要滑块
        assertEquals(400, post("/api/member/auth/login/password",
                bodyOf("identifier", phone, "password", "wrong"), null).code());
        assertEquals(ApiCodes.CAPTCHA_REQUIRED, post("/api/member/auth/login/password",
                bodyOf("identifier", phone, "password", PASSWORD), null).code());
        Result byPassword = post("/api/member/auth/login/password",
                bodyOf("identifier", phone, "password", PASSWORD, "captcha", solvedCaptcha(CAPTCHA_IP)), null);
        assertEquals(0, byPassword.code(), byPassword.msg());

        // 刷新轮换；登出后再拿旧 refresh token 也换不出新会话
        Result refreshed = post("/api/member/auth/refresh", bodyOf("refreshToken", register.text("refreshToken")));
        assertEquals(0, refreshed.code(), refreshed.msg());
        assertNotEquals(register.text("refreshToken"), refreshed.text("refreshToken"));
        assertEquals(0, post("/api/member/auth/logout", bodyOf("refreshToken", refreshed.text("refreshToken"))).code());
        assertEquals(401, post("/api/member/auth/refresh",
                bodyOf("refreshToken", refreshed.text("refreshToken"))).code());
    }

    @Test
    void smsLoginNeedsARegisteredPhone() throws Exception {
        String stranger = "13900002004";
        String code = smsCodeFor(stranger);
        assertEquals("该手机号未注册", post("/api/member/auth/login/sms",
                bodyOf("phone", stranger, "code", code), null).msg());

        long memberId = insertMember("13900002005", PASSWORD);
        Result bySms = post("/api/member/auth/login/sms",
                bodyOf("phone", "13900002005", "code", smsCodeFor("13900002005")), null);
        assertEquals(0, bySms.code(), bySms.msg());

        Result me = get("/api/member/auth/me", bySms.text("accessToken"));
        assertEquals(String.valueOf(memberId), me.data().path("member").path("id").asText());
    }

    @Test
    void aDisabledMemberIsRefusedEverywhere() throws Exception {
        long memberId = insertMember("13900002006", PASSWORD);
        String token = post("/api/member/auth/login/password",
                bodyOf("identifier", "13900002006", "password", PASSWORD), null).text("accessToken");

        rawUpdate("update member_user set status = 0 where id = ?", memberId);

        assertEquals(401, get("/api/member/auth/me", token).httpStatus());
        // 登录接口上用 403 而不是 401：客户端把 401 当成「未登录 / 会话过期」
        Result login = post("/api/member/auth/login/password",
                bodyOf("identifier", "13900002006", "password", PASSWORD), null);
        assertEquals(200, login.httpStatus());
        assertEquals(403, login.code());
        assertEquals("账号已被禁用", login.msg());
        assertEquals(false, post("/api/permissions/check", bodyOf("token", token), null)
                .data().path("valid").asBoolean());
    }

    @Test
    void adminInterventionsTakeEffectOnExistingSessions() throws Exception {
        long memberId = insertMember("13900002007", "Old#Pass1");
        String refresh = post("/api/member/auth/login/password",
                bodyOf("identifier", "13900002007", "password", "Old#Pass1"), null).text("refreshToken");
        String admin = superAdminToken();

        Result auths = get("/api/admin/members/" + memberId + "/auths", admin);
        assertEquals(0, auths.code(), auths.msg());
        long authId = auths.data().get(0).path("id").asLong();
        assertTrue(auths.data().get(0).get("credential") == null);

        // 最后一种登录方式不能解绑
        Result unbind = delete("/api/admin/members/" + memberId + "/auths/" + authId, admin);
        assertEquals("至少保留一种登录方式", unbind.msg());

        // 重置密码：旧会话作废，新密码可登录
        assertEquals(0, put("/api/admin/members/" + memberId + "/password",
                bodyOf("password", "New#Pass1"), admin).code());
        assertEquals(401, post("/api/member/auth/refresh", bodyOf("refreshToken", refresh)).code());
        Result relogin = post("/api/member/auth/login/password",
                bodyOf("identifier", "13900002007", "password", "New#Pass1"), null);
        assertEquals(0, relogin.code(), relogin.msg());

        // 禁用：已签发的 access token 立刻失效
        assertEquals(0, put("/api/admin/members/" + memberId + "/status", bodyOf("status", 0), admin).code());
        assertEquals(401, get("/api/member/auth/me", relogin.text("accessToken")).httpStatus());

        // 管理端接口自身的入参校验
        assertEquals(400, put("/api/admin/members/" + memberId + "/status", bodyOf("status", 2), admin).code());
        assertEquals(400, put("/api/admin/members/" + memberId + "/password", bodyOf("password", "123"), admin).code());
    }
}
