package com.iambase.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iambase.modules.captcha.SlideCaptchaService;
import com.iambase.modules.member.entity.MemberAuth;
import com.iambase.modules.member.entity.MemberUser;
import com.iambase.modules.member.mapper.MemberAuthMapper;
import com.iambase.modules.member.mapper.MemberUserMapper;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * 接口级集成测试的公共部分：通过 MockMvc 调用真实路由（拦截器、校验、切面全部生效），
 * 返回解析好的响应体。业务码在 {@code code}，载荷在 {@code data}；Long 字段按约定是字符串。
 */
abstract class ApiIntegrationTest extends MysqlIntegrationSupport {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    /** 内置管理员的种子密码 */
    protected static final String SEED_PASSWORD = "123456";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected SlideCaptchaService captchaService;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected SqlSessionTemplate sqlSessionTemplate;
    @Autowired
    protected MemberUserMapper memberUserMapper;
    @Autowired
    protected MemberAuthMapper memberAuthMapper;

    /** 一次接口调用的结果 */
    protected record Result(int httpStatus, JsonNode body) {
        int code() {
            return body == null ? -1 : body.path("code").asInt(-1);
        }

        String msg() {
            return body == null ? "" : body.path("msg").asText("");
        }

        JsonNode data() {
            return body == null ? null : body.path("data");
        }

        String text(String field) {
            return data().path(field).asText();
        }
    }

    protected Result call(HttpMethod method, String path, Object body, String token) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json(body));
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        MvcResult mvcResult = mvc.perform(builder).andReturn();
        String content = mvcResult.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new Result(mvcResult.getResponse().getStatus(),
                content.isBlank() ? null : objectMapper.readTree(content));
    }

    protected Result post(String path, Object body) throws Exception {
        return call(HttpMethod.POST, path, body, null);
    }

    protected Result post(String path, Object body, String token) throws Exception {
        return call(HttpMethod.POST, path, body, token);
    }

    protected Result get(String path, String token) throws Exception {
        return call(HttpMethod.GET, path, null, token);
    }

    protected Result put(String path, Object body, String token) throws Exception {
        return call(HttpMethod.PUT, path, body, token);
    }

    protected Result delete(String path, String token) throws Exception {
        return call(HttpMethod.DELETE, path, null, token);
    }

    protected String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    protected static Map<String, Object> bodyOf(Object... keyValues) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            body.put((String) keyValues[i], keyValues[i + 1]);
        }
        return body;
    }

    /**
     * 生成一份能通过校验的滑块答案。题目由真实的 SlideCaptchaService 签发，
     * 答案（缺口横坐标）只在服务端——测试从同一个 JVM 里的 bean 读出来。
     *
     * @param ipKey 频控用的标识：每个用例给不同的值，避免互相挤占「每 IP 每分钟 20 次」的额度
     */
    protected Map<String, Object> solvedCaptcha(String ipKey) {
        SlideCaptchaService.Challenge challenge = captchaService.issue(ipKey);
        Integer target = ReflectionTestUtils.invokeMethod(captchaService, "targetOf", challenge.captchaId());
        return bodyOf("captchaId", challenge.captchaId(), "offset", target, "costMillis", 400L);
    }

    /** 管理员登录，返回响应（含 accessToken / refreshToken / mustChangePassword） */
    protected Result login(String username, String password, Map<String, Object> captcha) throws Exception {
        java.util.Map<String, Object> body = bodyOf("username", username, "password", password);
        if (captcha != null) {
            body.put("captcha", captcha);
        }
        return post("/api/admin/auth/login", body);
    }

    /**
     * 在当前事务里直接改库。之后必须清掉 MyBatis 的一级缓存：同一事务共用一个 SqlSession，
     * 不清的话接下来的查询会把改动之前的结果原样返回
     */
    protected void rawUpdate(String sql, Object... args) {
        jdbc.update(sql, args);
        sqlSessionTemplate.clearCache();
    }

    protected long oneLong(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }

    /**
     * 密码由他人发放（创建 / 重置）的账号完成首登改密后的 access token。
     * 只在 @Transactional 的用例里使用：改密会更新 sys_user，用例结束回滚。
     */
    protected String activatedToken(String username, String issuedPassword) throws Exception {
        Result login = login(username, issuedPassword, null);
        assertEquals(0, login.code(), login.msg());
        assertTrue(login.data().path("mustChangePassword").asBoolean());
        Result change = put("/api/admin/auth/password",
                bodyOf("oldPassword", issuedPassword, "newPassword", "Own#Pass1"), login.text("accessToken"));
        assertEquals(0, change.code(), change.msg());
        return change.text("accessToken");
    }

    /** 直接落库一个带手机号口令的会员（绕开短信验证码的 60 秒发送间隔），返回会员 id */
    protected long insertMember(String phone, String rawPassword) {
        MemberUser member = new MemberUser();
        member.setNickname("小明");
        member.setAvatar("");
        member.setGender(0);
        member.setStatus(1);
        memberUserMapper.insert(member);
        MemberAuth auth = new MemberAuth();
        auth.setMemberId(member.getId());
        auth.setIdentityType("phone");
        auth.setIdentifier(phone);
        auth.setCredential(ENCODER.encode(rawPassword));
        memberAuthMapper.insert(auth);
        return member.getId();
    }

    /**
     * 内置管理员完成改密后的 access token。种子的 admin 带 must_change_pwd=1，改密会真的更新
     * sys_user——只在 @Transactional 的用例里调用（用例结束回滚，种子密码保持 123456）。
     */
    protected String superAdminToken() throws Exception {
        // 同一事务里只能改一次密：第二次再用种子密码登录就不对了。JUnit 每个用例新建实例，按实例缓存
        if (superAdminToken == null) {
            superAdminToken = changeSeedAdminPassword();
        }
        return superAdminToken;
    }

    private String superAdminToken;

    private String changeSeedAdminPassword() throws Exception {
        Result login = login("admin", SEED_PASSWORD, null);
        if (login.code() != 0) {
            throw new AssertionError("内置管理员登录失败（种子状态被别的用例改掉了？）: " + login.body());
        }
        Result change = put("/api/admin/auth/password",
                bodyOf("oldPassword", SEED_PASSWORD, "newPassword", "Brand#New1"), login.text("accessToken"));
        if (change.code() != 0) {
            throw new AssertionError("内置管理员改密失败: " + change.body());
        }
        return change.text("accessToken");
    }
}
