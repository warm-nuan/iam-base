package com.iambase.security;

import com.iambase.config.IamProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * RSA 签名密钥管理：每个身份域一把。首次启动自动生成并落盘到 keys-dir，
 * 之后从磁盘加载——重启不换钥，token 不失效。
 * 密钥文件已加入 .gitignore，严禁提交。
 */
@Component
public class KeyManager {

    private final Map<Domain, RSAKey> keys = new EnumMap<>(Domain.class);

    public KeyManager(IamProperties props) {
        try {
            Files.createDirectories(props.getKeysDir());
            for (Domain domain : Domain.values()) {
                keys.put(domain, loadOrCreate(domain, props.getKeysDir()));
            }
        } catch (Exception e) {
            throw new IllegalStateException("初始化 JWT 签名密钥失败: " + e.getMessage(), e);
        }
    }

    private RSAKey loadOrCreate(Domain domain, Path dir) throws Exception {
        Path priv = dir.resolve(domain.name().toLowerCase() + "-private.pem");
        Path pub = dir.resolve(domain.name().toLowerCase() + "-public.pem");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (!Files.exists(priv) && Files.exists(pub) || Files.exists(priv) && !Files.exists(pub)) {
            // 只剩一半：不重新生成——那等于静默换钥，已签发的 token 全部作废。宁可启动失败
            throw new IllegalStateException("签名密钥文件不完整（" + priv.getFileName() + " / " + pub.getFileName()
                    + " 只存在其一）。请从备份恢复缺失的文件；确认不需要保留旧 token 时，把两份文件一并删除后重启即可重新生成");
        }
        if (Files.exists(priv) && Files.exists(pub)) {
            PrivateKey privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(readPem(priv)));
            PublicKey publicKey = kf.generatePublic(new X509EncodedKeySpec(readPem(pub)));
            return build(domain, privateKey, publicKey);
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        writePem(priv, keyPair.getPrivate().getEncoded(), "PRIVATE KEY");
        writePem(pub, keyPair.getPublic().getEncoded(), "PUBLIC KEY");
        return build(domain, keyPair.getPrivate(), keyPair.getPublic());
    }

    private RSAKey build(Domain domain, PrivateKey privateKey, PublicKey publicKey) {
        return new RSAKey.Builder((RSAPublicKey) publicKey)
                .privateKey(privateKey)
                .keyID(domain.getKid())
                .algorithm(JWSAlgorithm.RS256)
                .keyUse(KeyUse.SIGNATURE)
                .build();
    }

    /** JWKS 端点用：只暴露公钥 */
    public JWKSet jwkSet() {
        return new JWKSet(List.of(
                keys.get(Domain.ADMIN).toPublicJWK(),
                keys.get(Domain.MEMBER).toPublicJWK()));
    }

    public RSAKey key(Domain domain) {
        return keys.get(domain);
    }

    private static byte[] readPem(Path path) throws Exception {
        String text = Files.readString(path);
        String base64 = text.replaceAll("-----.+?-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(base64);
    }

    private static void writePem(Path path, byte[] der, String type) throws Exception {
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der);
        String pem = "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----\n";
        try {
            // 私钥落盘即 600（仅属主可读写）：泄露的私钥可以伪造任意 token
            try (var channel = Files.newByteChannel(path,
                    java.util.Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                channel.write(java.nio.ByteBuffer.wrap(pem.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
            }
        } catch (UnsupportedOperationException e) {
            // 非 POSIX 文件系统（如 Windows）：退回默认权限，由部署方自行收紧目录权限
            Files.writeString(path, pem, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }
    }
}
