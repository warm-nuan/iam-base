package com.iambase.security;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import com.iambase.modules.system.entity.SysRefreshToken;
import com.iambase.modules.system.mapper.SysRefreshTokenMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;

/**
 * access token：RS256 JWT（无状态，业务方可用公钥本地验签）
 * refresh token：随机串，库中只存 SHA-256 摘要，使用即轮换。
 */
@Service
public class TokenService {

    private final KeyManager keyManager;
    private final IamProperties props;
    private final SysRefreshTokenMapper refreshTokenMapper;
    private final SecureRandom random = new SecureRandom();

    public TokenService(KeyManager keyManager, IamProperties props,
                        SysRefreshTokenMapper refreshTokenMapper) {
        this.keyManager = keyManager;
        this.props = props;
        this.refreshTokenMapper = refreshTokenMapper;
    }

    public record AccessPrincipal(long userId, Domain domain, Integer ver) {}

    // ────────────────────────── access token ──────────────────────────

    public String issueAccessToken(Domain domain, long userId, String username, Integer tokenVersion) {
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .issuer("iam-base")
                .subject(String.valueOf(userId))
                .jwtID(UUID.randomUUID().toString())
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plus(accessTtl(domain))))
                .claim("domain", domain.name().toLowerCase());
        if (username != null) {
            builder.claim("name", username);
        }
        if (tokenVersion != null) {
            builder.claim("ver", tokenVersion);
        }
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256)
                        .keyID(domain.getKid())
                        .type(JOSEObjectType.JWT)
                        .build(),
                builder.build());
        try {
            jwt.sign(new RSASSASigner(keyManager.key(domain)));
        } catch (JOSEException e) {
            throw new IllegalStateException("签发 token 失败", e);
        }
        return jwt.serialize();
    }

    /**
     * 校验 access token。expected 为 null 时不限定域（供 /api/permissions/check 使用）。
     */
    public AccessPrincipal verifyAccessToken(String token, Domain expected) {
        SignedJWT jwt;
        try {
            jwt = SignedJWT.parse(token);
        } catch (Exception e) {
            throw new BizException(401, "token 格式错误", "token.malformed");
        }
        Domain actual = Domain.fromKid(jwt.getHeader().getKeyID());
        if (actual == null) {
            throw new BizException(401, "token 无效", "token.invalid");
        }
        if (expected != null && actual != expected) {
            throw new BizException(401, "token 身份域不匹配", "token.domainMismatch");
        }
        try {
            if (!jwt.verify(new RSASSAVerifier(keyManager.key(actual)))) {
                throw new BizException(401, "token 签名校验失败", "token.badSignature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (new Date().after(claims.getExpirationTime())) {
                throw new BizException(401, "token 已过期", "token.expired");
            }
            Integer ver = claims.getIntegerClaim("ver");
            return new AccessPrincipal(Long.parseLong(claims.getSubject()), actual, ver);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(401, "token 校验失败", "token.verifyFailed");
        }
    }

    // ────────────────────────── refresh token ──────────────────────────

    public String issueRefreshToken(Domain domain, long userId, String ip) {
        byte[] buf = new byte[32];
        random.nextBytes(buf);
        String raw = HexFormat.of().formatHex(buf);
        SysRefreshToken entity = new SysRefreshToken();
        entity.setTokenHash(sha256(raw));
        entity.setDomain(domain.name().toLowerCase());
        entity.setUserId(userId);
        entity.setExpiresAt(LocalDateTime.now().plus(refreshTtl(domain)));
        entity.setCreatedIp(ip == null ? "" : ip);
        refreshTokenMapper.insert(entity);
        return raw;
    }

    /**
     * 校验并消费（轮换制：旧 refresh token 立即作废）。返回 userId。
     * 消费是一条带条件的 DELETE：并发的两个请求拿着同一个 token 进来，只有一个删得到行，
     * 另一个按无效处理——否则「用一次即作废」在并发下不成立。
     */
    public long consumeRefreshToken(String raw, Domain expected) {
        SysRefreshToken entity = refreshTokenMapper.selectOne(
                Wrappers.<SysRefreshToken>lambdaQuery()
                        .eq(SysRefreshToken::getTokenHash, sha256(raw)));
        if (entity == null) {
            throw new BizException(401, "refresh token 无效", "refresh.invalid");
        }
        if (!entity.getDomain().equalsIgnoreCase(expected.name())) {
            throw new BizException(401, "refresh token 身份域不匹配", "refresh.domainMismatch");
        }
        int consumed = refreshTokenMapper.delete(Wrappers.<SysRefreshToken>lambdaQuery()
                .eq(SysRefreshToken::getId, entity.getId())
                .eq(SysRefreshToken::getTokenHash, entity.getTokenHash()));
        if (consumed == 0) {
            // 已被并发请求消费：同一个 token 不能换出两对新会话
            throw new BizException(401, "refresh token 无效", "refresh.invalid");
        }
        if (entity.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new BizException(401, "refresh token 已过期，请重新登录", "refresh.expired");
        }
        return entity.getUserId();
    }

    public void revokeRefreshToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        refreshTokenMapper.delete(Wrappers.<SysRefreshToken>lambdaQuery()
                .eq(SysRefreshToken::getTokenHash, sha256(raw)));
    }

    /** 用户被禁用时，吊销其全部 refresh token */
    public void revokeAllRefreshTokens(Domain domain, long userId) {
        refreshTokenMapper.delete(Wrappers.<SysRefreshToken>lambdaQuery()
                .eq(SysRefreshToken::getDomain, domain.name().toLowerCase())
                .eq(SysRefreshToken::getUserId, userId));
    }

    /**
     * 清理已过期的 refresh token 行。refresh token 只在「被使用 / 被吊销」时删除，
     * 用户直接关掉浏览器的那一部分会永远留在表里——每次登录 +1 行，不清理只增不减。
     * 由 {@code HousekeepingJob} 每天低峰调用；多实例各自跑也只是重复删同一批不存在的行，无需加锁。
     */
    public void purgeExpiredRefreshTokens() {
        refreshTokenMapper.delete(Wrappers.<SysRefreshToken>lambdaQuery()
                .lt(SysRefreshToken::getExpiresAt, LocalDateTime.now()));
    }

    // ────────────────────────── helper ──────────────────────────

    private Duration accessTtl(Domain domain) {
        var token = props.getToken();
        return domain == Domain.ADMIN ? token.getAdminAccessTtl() : token.getMemberAccessTtl();
    }

    private Duration refreshTtl(Domain domain) {
        var token = props.getToken();
        return domain == Domain.ADMIN ? token.getAdminRefreshTtl() : token.getMemberRefreshTtl();
    }

    private static String sha256(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
