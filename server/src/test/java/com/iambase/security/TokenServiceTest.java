package com.iambase.security;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.system.entity.SysRefreshToken;
import com.iambase.modules.system.mapper.SysRefreshTokenMapper;
import com.iambase.testutil.TestSupport;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * access token 的签发 / 验签（重点是两域的密码学隔离）与 refresh token 的摘要存储、轮换。
 * 用真实 KeyManager（密钥落在临时目录），只把 Mapper 换成 mock。
 */
@ExtendWith(MockitoExtension.class)
class TokenServiceTest {

    @TempDir
    Path keysDir;

    @Mock
    private SysRefreshTokenMapper refreshTokenMapper;

    private final IamProperties props = new IamProperties();
    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        props.setKeysDir(keysDir);
        tokenService = new TokenService(new KeyManager(props), props, refreshTokenMapper);
    }

    /** 执行一次验签，断言它以 401 被拒，返回拒绝原因的词条 key */
    private static String rejectedKey(Runnable verification) {
        BizException e = assertThrows(BizException.class, verification::run);
        assertEquals(401, e.getCode());
        return e.getMsgKey();
    }

    // ────────────────────────── access token ──────────────────────────

    @Test
    void adminTokenRoundTripsWithExpectedClaims() throws Exception {
        String token = tokenService.issueAccessToken(Domain.ADMIN, 7L, "ops", 3);

        SignedJWT jwt = SignedJWT.parse(token);
        assertEquals("iam-admin", jwt.getHeader().getKeyID());
        assertEquals(JWSAlgorithm.RS256, jwt.getHeader().getAlgorithm());
        assertEquals(JOSEObjectType.JWT, jwt.getHeader().getType());
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertEquals("iam-base", claims.getIssuer());
        assertEquals("7", claims.getSubject());
        assertEquals("ops", claims.getStringClaim("name"));
        assertEquals("admin", claims.getStringClaim("domain"));
        assertEquals(3, claims.getIntegerClaim("ver"));
        assertEquals(120, Duration.between(claims.getIssueTime().toInstant(),
                claims.getExpirationTime().toInstant()).toMinutes(), "管理域 access token 默认 2 小时");

        TokenService.AccessPrincipal principal = tokenService.verifyAccessToken(token, Domain.ADMIN);
        assertEquals(7L, principal.userId());
        assertEquals(Domain.ADMIN, principal.domain());
        assertEquals(3, principal.ver());
    }

    @Test
    void memberTokenRoundTripsWithMemberTtl() throws Exception {
        String token = tokenService.issueAccessToken(Domain.MEMBER, 9L, "小明", null);

        SignedJWT jwt = SignedJWT.parse(token);
        assertEquals("iam-member", jwt.getHeader().getKeyID());
        JWTClaimsSet claims = jwt.getJWTClaimsSet();
        assertEquals("9", claims.getSubject());
        assertEquals("member", claims.getStringClaim("domain"));
        assertNull(claims.getClaim("ver"), "会员域没有 token_version");
        assertEquals(12, Duration.between(claims.getIssueTime().toInstant(),
                claims.getExpirationTime().toInstant()).toHours(), "会员域 access token 默认 12 小时");

        TokenService.AccessPrincipal principal = tokenService.verifyAccessToken(token, Domain.MEMBER);
        assertEquals(9L, principal.userId());
        assertEquals(Domain.MEMBER, principal.domain());
        assertNull(principal.ver());
    }

    @Test
    void tokensOfOneDomainAreRejectedInTheOther() {
        String adminToken = tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0);
        String memberToken = tokenService.issueAccessToken(Domain.MEMBER, 1L, "admin", null);

        assertEquals("token.domainMismatch",
                rejectedKey(() -> tokenService.verifyAccessToken(memberToken, Domain.ADMIN)));
        assertEquals("token.domainMismatch",
                rejectedKey(() -> tokenService.verifyAccessToken(adminToken, Domain.MEMBER)));
    }

    @Test
    void memberKeyCannotForgeAnAdminTokenEvenWithTheAdminKid() throws Exception {
        // 拿会员域私钥签一个 header 自称 iam-admin 的 token：签名必须过不了管理域公钥
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("iam-base").subject("1").claim("domain", "admin").claim("ver", 0)
                .expirationTime(new Date(System.currentTimeMillis() + 60_000)).build();
        SignedJWT forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("iam-admin").type(JOSEObjectType.JWT).build(), claims);
        forged.sign(new RSASSASigner(new KeyManager(props).key(Domain.MEMBER)));

        assertEquals("token.badSignature",
                rejectedKey(() -> tokenService.verifyAccessToken(forged.serialize(), Domain.ADMIN)));
    }

    @Test
    void tamperedPayloadIsRejectedBySignature() {
        String[] parts = tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0).split("\\.");
        String escalated = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"iss\":\"iam-base\",\"sub\":\"1\",\"ver\":999,\"domain\":\"admin\"}"
                        .getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + escalated + "." + parts[2];

        assertEquals("token.badSignature",
                rejectedKey(() -> tokenService.verifyAccessToken(tampered, Domain.ADMIN)));
    }

    @Test
    void rejectsMalformedTokens() {
        assertEquals("token.malformed", rejectedKey(() -> tokenService.verifyAccessToken("not-a-jwt", Domain.ADMIN)));
        assertEquals("token.malformed", rejectedKey(() -> tokenService.verifyAccessToken("", Domain.ADMIN)));
        assertEquals("token.malformed", rejectedKey(() -> tokenService.verifyAccessToken("a.b", Domain.ADMIN)));
    }

    @Test
    void rejectsTokensSignedUnderAnUnknownKid() throws Exception {
        SignedJWT foreign = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("some-other-service").type(JOSEObjectType.JWT).build(),
                new JWTClaimsSet.Builder().subject("1").build());
        foreign.sign(new RSASSASigner(new KeyManager(props).key(Domain.ADMIN)));

        assertEquals("token.invalid", rejectedKey(() -> tokenService.verifyAccessToken(foreign.serialize(), null)));
    }

    @Test
    void rejectsExpiredTokenEvenWithValidSignature() {
        props.getToken().setAdminAccessTtl(Duration.ofSeconds(-30));
        String token = tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0);

        assertEquals("token.expired", rejectedKey(() -> tokenService.verifyAccessToken(token, Domain.ADMIN)));
    }

    @Test
    void unscopedVerificationAcceptsBothDomains() {
        // 供 /api/permissions/check 使用：expected = null 时按 kid 自行判定身份域
        String adminToken = tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0);
        String memberToken = tokenService.issueAccessToken(Domain.MEMBER, 2L, "m", null);

        assertEquals(Domain.ADMIN, tokenService.verifyAccessToken(adminToken, null).domain());
        assertEquals(Domain.MEMBER, tokenService.verifyAccessToken(memberToken, null).domain());
    }

    @Test
    void everyIssueYieldsADistinctToken() {
        assertNotEquals(tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0),
                tokenService.issueAccessToken(Domain.ADMIN, 1L, "admin", 0), "jti 随机");
    }

    // ────────────────────────── refresh token ──────────────────────────

    private static SysRefreshToken stored(String domain, long userId, LocalDateTime expiresAt) {
        SysRefreshToken entity = new SysRefreshToken();
        entity.setId(100L);
        entity.setTokenHash("stored-digest");
        entity.setDomain(domain);
        entity.setUserId(userId);
        entity.setExpiresAt(expiresAt);
        return entity;
    }

    @Test
    void refreshTokenIsStoredAsSha256DigestOnly() throws Exception {
        LocalDateTime before = LocalDateTime.now();
        String raw = tokenService.issueRefreshToken(Domain.ADMIN, 7L, "10.0.0.9");

        ArgumentCaptor<SysRefreshToken> captor = ArgumentCaptor.forClass(SysRefreshToken.class);
        verify(refreshTokenMapper).insert(captor.capture());
        SysRefreshToken stored = captor.getValue();

        assertTrue(raw.matches("[0-9a-f]{64}"), "refresh token 为 32 字节随机数的十六进制: " + raw);
        assertEquals(TestSupport.sha256Hex(raw), stored.getTokenHash());
        assertNotEquals(raw, stored.getTokenHash(), "库中不得保存明文 refresh token");
        assertEquals("admin", stored.getDomain());
        assertEquals(7L, stored.getUserId());
        assertEquals("10.0.0.9", stored.getCreatedIp());
        assertTrue(stored.getExpiresAt().isAfter(before.plusDays(7).minusMinutes(1))
                        && stored.getExpiresAt().isBefore(LocalDateTime.now().plusDays(7).plusMinutes(1)),
                "管理域 refresh token 默认 7 天");
    }

    @Test
    void memberRefreshTokenUsesMemberTtlAndLowercaseDomain() {
        LocalDateTime before = LocalDateTime.now();
        tokenService.issueRefreshToken(Domain.MEMBER, 7L, null);

        ArgumentCaptor<SysRefreshToken> captor = ArgumentCaptor.forClass(SysRefreshToken.class);
        verify(refreshTokenMapper).insert(captor.capture());
        assertEquals("member", captor.getValue().getDomain());
        assertEquals("", captor.getValue().getCreatedIp());
        assertTrue(captor.getValue().getExpiresAt().isAfter(before.plusDays(30).minusMinutes(1)),
                "会员域 refresh token 默认 30 天");
    }

    @Test
    void everyIssueYieldsADistinctRefreshToken() {
        assertNotEquals(tokenService.issueRefreshToken(Domain.ADMIN, 1L, ""),
                tokenService.issueRefreshToken(Domain.ADMIN, 1L, ""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void consumeLooksUpByDigestAndRotates() {
        String raw = tokenService.issueRefreshToken(Domain.ADMIN, 7L, "");
        ArgumentCaptor<SysRefreshToken> issued = ArgumentCaptor.forClass(SysRefreshToken.class);
        verify(refreshTokenMapper).insert(issued.capture());
        SysRefreshToken stored = issued.getValue();
        stored.setId(100L);
        when(refreshTokenMapper.selectOne(any())).thenReturn(stored);
        when(refreshTokenMapper.delete(any())).thenReturn(1);

        long userId = tokenService.consumeRefreshToken(raw, Domain.ADMIN);

        assertEquals(7L, userId);
        // 旧 refresh token 用一次即作废；删除条件同时带 id 与摘要
        ArgumentCaptor<Wrapper<SysRefreshToken>> delete = ArgumentCaptor.forClass(Wrapper.class);
        verify(refreshTokenMapper).delete(delete.capture());
        String sql = TestSupport.sql(delete.getValue());
        assertTrue(sql.contains("id") && sql.contains("token_hash"), sql);
        assertTrue(TestSupport.params(delete.getValue()).contains(100L));
        assertTrue(TestSupport.params(delete.getValue()).contains(stored.getTokenHash()));
    }

    @Test
    void consumeLostByAnotherConcurrentRequestIsRejected() {
        // 并发的两个请求拿着同一个 token：只有一个删得到行，另一个按无效处理
        when(refreshTokenMapper.selectOne(any()))
                .thenReturn(stored("admin", 7L, LocalDateTime.now().plusDays(1)));
        when(refreshTokenMapper.delete(any())).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> tokenService.consumeRefreshToken("raw", Domain.ADMIN));

        assertEquals(401, e.getCode());
        assertEquals("refresh.invalid", e.getMsgKey());
    }

    @Test
    void consumedRefreshTokenCannotBeReplayed() {
        when(refreshTokenMapper.selectOne(any())).thenReturn(null); // 上一次消费时已被删除

        BizException e = assertThrows(BizException.class,
                () -> tokenService.consumeRefreshToken("deadbeef", Domain.ADMIN));

        assertEquals(401, e.getCode());
        assertEquals("refresh.invalid", e.getMsgKey());
    }

    @Test
    void memberRefreshTokenCannotBeUsedInTheAdminDomain() {
        when(refreshTokenMapper.selectOne(any()))
                .thenReturn(stored("member", 7L, LocalDateTime.now().plusDays(1)));

        BizException e = assertThrows(BizException.class,
                () -> tokenService.consumeRefreshToken("raw", Domain.ADMIN));

        assertEquals(401, e.getCode());
        assertEquals("refresh.domainMismatch", e.getMsgKey());
        verify(refreshTokenMapper, never()).delete(any()); // 域不匹配：token 不能被这次调用销毁
    }

    @Test
    @SuppressWarnings("unchecked")
    void expiredRefreshTokenIsDeletedAndRejected() {
        when(refreshTokenMapper.selectOne(any()))
                .thenReturn(stored("admin", 7L, LocalDateTime.now().minusMinutes(1)));
        when(refreshTokenMapper.delete(any())).thenReturn(1);

        BizException e = assertThrows(BizException.class,
                () -> tokenService.consumeRefreshToken("raw", Domain.ADMIN));

        assertEquals(401, e.getCode());
        assertEquals("refresh.expired", e.getMsgKey());
        verify(refreshTokenMapper).delete(any()); // 过期行顺手清掉
    }

    @Test
    @SuppressWarnings("unchecked")
    void purgeRemovesOnlyRowsThatAlreadyExpired() {
        tokenService.purgeExpiredRefreshTokens();

        ArgumentCaptor<Wrapper<SysRefreshToken>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(refreshTokenMapper).delete(captor.capture());
        String sql = TestSupport.sql(captor.getValue());
        assertTrue(sql.contains("expires_at <"), sql);
        assertEquals(1, sql.split("AND|OR", -1).length, "清理条件不得波及未过期的行: " + sql);
        Object threshold = TestSupport.params(captor.getValue()).iterator().next();
        assertTrue(threshold instanceof LocalDateTime now && !now.isAfter(LocalDateTime.now()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void revokeDeletesByDigestAndIgnoresBlankTokens() throws Exception {
        tokenService.revokeRefreshToken(null);
        tokenService.revokeRefreshToken("  ");
        verify(refreshTokenMapper, never()).delete(any());

        tokenService.revokeRefreshToken("raw-token-value");

        ArgumentCaptor<Wrapper<SysRefreshToken>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(refreshTokenMapper, times(1)).delete(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("token_hash"));
        assertTrue(TestSupport.params(captor.getValue()).contains(TestSupport.sha256Hex("raw-token-value")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void revokeAllIsScopedToDomainAndUser() {
        tokenService.revokeAllRefreshTokens(Domain.MEMBER, 7L);

        ArgumentCaptor<Wrapper<SysRefreshToken>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(refreshTokenMapper).delete(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("domain"));
        assertTrue(TestSupport.sql(captor.getValue()).contains("user_id"));
        // 同一个 userId 在两个域里可能属于不同的人：域名必须显式落在条件里
        assertTrue(TestSupport.params(captor.getValue()).contains("member"));
        assertTrue(TestSupport.params(captor.getValue()).contains(7L));
    }
}
