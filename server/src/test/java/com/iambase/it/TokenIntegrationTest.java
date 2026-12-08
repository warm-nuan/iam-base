package com.iambase.it;

import com.iambase.common.BizException;
import com.iambase.security.Domain;
import com.iambase.security.TokenService;
import com.iambase.modules.system.service.SysUserService;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * refresh token 的并发与清理、账号状态在两个入口（拦截器 / permissions/check）的一致性、JWKS。
 * 不加 @Transactional：并发线程各自拿独立连接，必须看得到已提交的数据。
 */
class TokenIntegrationTest extends ApiIntegrationTest {

    @Autowired
    private TokenService tokenService;
    @Autowired
    private SysUserService userService;

    @Test
    void oneRefreshTokenCanBeRedeemedOnlyOnceEvenUnderConcurrency() throws Exception {
        String raw = tokenService.issueRefreshToken(Domain.MEMBER, 424242L, "");
        String digest = TestSupport.sha256Hex(raw);
        int threads = 8;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit((Callable<Boolean>) () -> {
                    try {
                        return tokenService.consumeRefreshToken(raw, Domain.MEMBER) == 424242L;
                    } catch (BizException e) {
                        return false;
                    }
                }));
            }
            List<String> outcomes = new CopyOnWriteArrayList<>();
            for (Future<Boolean> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS) ? "redeemed" : "rejected");
            }
            assertEquals(1, outcomes.stream().filter("redeemed"::equals).count(), String.valueOf(outcomes));
            assertEquals(threads - 1, outcomes.stream().filter("rejected"::equals).count(), String.valueOf(outcomes));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(0, oneLong("select count(*) from sys_refresh_token where token_hash = ?", digest));
        // 再来一次也是无效
        assertEquals(401, assertRejectedCode(() -> tokenService.consumeRefreshToken(raw, Domain.MEMBER)));
    }

    private static int assertRejectedCode(Runnable call) {
        try {
            call.run();
        } catch (BizException e) {
            return e.getCode();
        }
        throw new AssertionError("应当被拒绝");
    }

    @Test
    void purgeRemovesOnlyRowsThatHaveAlreadyExpired() throws Exception {
        String expired = tokenService.issueRefreshToken(Domain.MEMBER, 9001L, "");
        String valid = tokenService.issueRefreshToken(Domain.MEMBER, 9002L, "");
        jdbc.update("update sys_refresh_token set expires_at = date_sub(now(), interval 1 day) where user_id = 9001");

        tokenService.purgeExpiredRefreshTokens();

        assertEquals(0, oneLong("select count(*) from sys_refresh_token where token_hash = ?", TestSupport.sha256Hex(expired)));
        assertEquals(1, oneLong("select count(*) from sys_refresh_token where token_hash = ?", TestSupport.sha256Hex(valid)));
        jdbc.update("delete from sys_refresh_token where user_id in (9001, 9002)");
    }

    @Test
    void accountStateIsAppliedIdenticallyByTheInterceptorAndThePermissionCheck() throws Exception {
        userService.create("it_state", "Temp#Pass1", null, null, null, null, 1L);
        long userId = oneLong("select id from sys_user where username = 'it_state'");
        String token = login("it_state", "Temp#Pass1", null).text("accessToken");

        assertEquals(0, get("/api/admin/auth/me", token).code());
        assertEquals(true, post("/api/permissions/check", bodyOf("token", token), null)
                .data().path("valid").asBoolean());

        // 改密 → token_version + 1：旧 access token 在两个入口同时失效，原因也一致
        userService.resetPassword(userId, "Other#Pass1", 1L);
        Result stale = get("/api/admin/auth/me", token);
        assertEquals(401, stale.httpStatus());
        assertEquals("登录状态已失效，请重新登录", stale.msg());
        Result staleCheck = post("/api/permissions/check", bodyOf("token", token), null);
        assertEquals(false, staleCheck.data().path("valid").asBoolean());
        assertEquals("登录状态已失效，请重新登录", staleCheck.data().path("reason").asText());
        assertTrue(staleCheck.data().get("userId") == null, "校验失败后不残留 userId");

        // 换新密码登录成功后又被禁用
        String fresh = login("it_state", "Other#Pass1", null).text("accessToken");
        userService.update(userId, null, null, null, 0, 1L);
        assertEquals("账号已被禁用", get("/api/admin/auth/me", fresh).msg());
        assertEquals("账号已被禁用", post("/api/permissions/check", bodyOf("token", fresh), null)
                .data().path("reason").asText());
        assertEquals(403, login("it_state", "Other#Pass1", null).code());

        // 禁用时吊销了全部 refresh token
        assertEquals(0, oneLong("select count(*) from sys_refresh_token where user_id = ? and domain = 'admin'", userId));
    }

    @Test
    void jwksIsPublicAndCarriesOnlyPublicKeys() throws Exception {
        Result jwks = get("/.well-known/jwks.json", null);

        assertEquals(200, jwks.httpStatus());
        assertEquals(2, jwks.body().path("keys").size());
        List<String> kids = new java.util.ArrayList<>();
        jwks.body().path("keys").forEach(key -> {
            kids.add(key.path("kid").asText());
            assertEquals("RS256", key.path("alg").asText());
            assertNull(key.get("d"), "JWKS 不得包含私钥");
            assertNull(key.get("p"));
            assertFalse(key.path("n").asText().isBlank());
        });
        assertEquals(List.of("iam-admin", "iam-member"), kids.stream().sorted().toList());
    }
}
