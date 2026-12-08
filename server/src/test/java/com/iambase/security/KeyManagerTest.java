package com.iambase.security;

import com.iambase.config.IamProperties;
import com.iambase.modules.jwks.JwksController;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 签名密钥管理：每个身份域一把独立密钥，首次生成落盘、之后重启复用，对外只暴露公钥。
 */
class KeyManagerTest {

    @TempDir
    Path keysDir;

    private final IamProperties props = new IamProperties();

    @BeforeEach
    void setUp() {
        props.setKeysDir(keysDir);
    }

    private Path file(String name) {
        return keysDir.resolve(name);
    }

    @Test
    void firstStartGeneratesOneKeypairPerDomain() throws Exception {
        new KeyManager(props);

        for (String domain : List.of("admin", "member")) {
            assertTrue(Files.readString(file(domain + "-private.pem"))
                    .startsWith("-----BEGIN PRIVATE KEY-----"), domain + " 私钥未落盘");
            assertTrue(Files.readString(file(domain + "-public.pem"))
                    .startsWith("-----BEGIN PUBLIC KEY-----"), domain + " 公钥未落盘");
        }
    }

    @Test
    void domainsNeverShareSigningMaterial() throws Exception {
        KeyManager km = new KeyManager(props);
        RSAKey admin = km.key(Domain.ADMIN);
        RSAKey member = km.key(Domain.MEMBER);

        assertEquals("iam-admin", admin.getKeyID());
        assertEquals("iam-member", member.getKeyID());
        assertEquals(JWSAlgorithm.RS256, admin.getAlgorithm());
        assertEquals(JWSAlgorithm.RS256, member.getAlgorithm());
        // 私钥、模数都不同：持有会员域私钥伪造不出管理域 token（签名层面见 TokenServiceTest）
        assertFalse(Arrays.equals(admin.toPrivateKey().getEncoded(), member.toPrivateKey().getEncoded()));
        assertNotEquals(admin.getModulus(), member.getModulus());
        assertEquals(2048, admin.size());
        assertEquals(2048, member.size());
    }

    @Test
    void restartReloadsTheSameKeysInsteadOfRotating() throws Exception {
        KeyManager first = new KeyManager(props);
        byte[] adminPrivateBefore = Files.readAllBytes(file("admin-private.pem"));
        RSAKey adminBefore = first.key(Domain.ADMIN);
        RSAKey memberBefore = first.key(Domain.MEMBER);

        KeyManager second = new KeyManager(props); // 模拟重启

        assertArrayEquals(adminPrivateBefore, Files.readAllBytes(file("admin-private.pem")));
        assertEquals(adminBefore.toPublicJWK(), second.key(Domain.ADMIN).toPublicJWK(),
                "重启换钥会让已签发的 token 全部失效");
        assertEquals(memberBefore.toPublicJWK(), second.key(Domain.MEMBER).toPublicJWK());
        assertArrayEquals(adminBefore.toPrivateKey().getEncoded(),
                second.key(Domain.ADMIN).toPrivateKey().getEncoded());
    }

    @Test
    void keyFilesAreReadableByTheirOwnerOnly() throws Exception {
        new KeyManager(props);
        java.nio.file.FileSystem fs = keysDir.getFileSystem();
        // 非 POSIX 文件系统（如 Windows）没有属主权限位：由部署方自行收紧目录权限
        Assumptions.assumeTrue(fs.supportedFileAttributeViews().contains("posix"));

        for (String name : List.of("admin-private.pem", "member-private.pem",
                "admin-public.pem", "member-public.pem")) {
            // 泄露的私钥可以伪造任意 token：落盘即 600
            assertEquals(java.util.Set.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(file(name)), name);
        }
    }

    @Test
    void aHalfPresentKeypairFailsClosedInsteadOfSilentlyRotating() throws Exception {
        // 只剩一把钥匙（另一个人为丢失 / 损坏）：宁可启动失败，也不能悄悄换钥——
        // 换钥会让所有已签发 token 失效，且外部服务缓存的 JWKS 公钥全部对不上
        new KeyManager(props);
        byte[] privateKeyBefore = Files.readAllBytes(file("admin-private.pem"));
        Files.delete(file("admin-public.pem"));

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new KeyManager(props));

        assertTrue(e.getMessage().contains("签名密钥文件不完整"), e.getMessage());
        assertTrue(e.getMessage().contains("admin-public.pem"), "报错要指明缺的是哪个文件: " + e.getMessage());
        // 磁盘上那把旧私钥原样保留，没有被覆盖
        assertArrayEquals(privateKeyBefore, Files.readAllBytes(file("admin-private.pem")));
    }

    @Test
    void jwksExposesPublicHalvesOnly() {
        List<JWK> keys = new KeyManager(props).jwkSet().getKeys();

        assertEquals(2, keys.size());
        for (JWK key : keys) {
            assertFalse(key.isPrivate(), "JWKS 不得包含私钥");
            assertNull(key.toJSONObject().get("d"), "JWKS 泄露了私钥指数");
            assertEquals(KeyUse.SIGNATURE, key.getKeyUse());
            assertEquals(JWSAlgorithm.RS256, key.getAlgorithm());
        }
        assertEquals(List.of("iam-admin", "iam-member"), keys.stream().map(JWK::getKeyID).sorted().toList());
    }

    @Test
    @SuppressWarnings("unchecked")
    void jwksEndpointServesThePublicDocument() {
        Map<String, Object> body = new JwksController(new KeyManager(props)).jwks();
        List<Map<String, Object>> keys = (List<Map<String, Object>>) body.get("keys");

        assertEquals(2, keys.size());
        for (Map<String, Object> key : keys) {
            // 外部服务按标准 JWKS 字段本地验签；私钥相关字段一个都不能出现
            assertEquals(List.of("alg", "e", "kid", "kty", "n", "use"), key.keySet().stream().sorted().toList());
            assertEquals("RSA", key.get("kty"));
            assertEquals("RS256", key.get("alg"));
            assertEquals("sig", key.get("use"));
        }
    }
}
