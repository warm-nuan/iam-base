package com.iambase.it;

import com.iambase.testutil.ControllerTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.function.Function;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 来源维度的登录限流，端到端：同一个来源连续失败到阈值后，后续登录直接 429，
 * 并且不再往登录日志里写行。用独立的来源地址（203.0.113.77），
 * 不和其它集成测试共用的 127.0.0.1 计数混在一起。
 */
class SourceThrottleIntegrationTest extends MysqlIntegrationSupport {

    /** 来源阈值调小，免得测试自己刷 30 次才会触发 */
    @DynamicPropertySource
    static void tightSourceLimit(DynamicPropertyRegistry registry) {
        registry.add("iam.login.ip-max-failures", () -> "3");
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private static final Function<MockHttpServletRequestBuilder, MockHttpServletRequestBuilder> FROM_THE_BAD_SOURCE =
            builder -> builder.with(request -> {
                request.setRemoteAddr("203.0.113.77");
                return request;
            });

    @Test
    void aSourceThatKeepsFailingIsCutOffAndLeavesNoFurtherTrace() throws Exception {
        String username = "no-such-user-" + System.nanoTime();
        String body = ControllerTestSupport.json(new Login(username, "wrong-password"));
        long rowsBefore = loginLogRows(username);

        // 第 1 次：密码错误；第 2、3 次：已失败过，不带滑块 → 4001。三次都记登录日志
        for (int attempt = 1; attempt <= 3; attempt++) {
            int expected = attempt == 1 ? 400 : 4001;
            mvc.perform(FROM_THE_BAD_SOURCE.apply(post("/api/admin/auth/login")
                            .contentType("application/json").content(body)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(expected));
        }
        assertEquals(rowsBefore + 3, loginLogRows(username));

        // 第 4 次：来源被限制。换一个账号名也一样——限的是来源不是账号
        String other = "another-" + System.nanoTime();
        mvc.perform(FROM_THE_BAD_SOURCE.apply(post("/api/admin/auth/login")
                        .contentType("application/json")
                        .content(ControllerTestSupport.json(new Login(other, "wrong-password")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.msg").value(containsString("频繁")));
        assertEquals(0, loginLogRows(other), "被来源限制拒绝的请求不写登录日志");
        assertEquals(rowsBefore + 3, loginLogRows(username));
    }

    private long loginLogRows(String username) {
        Long count = jdbc.queryForObject("select count(*) from sys_login_log where username = ?", Long.class, username);
        return count == null ? 0 : count;
    }

    private record Login(String username, String password) {}
}
