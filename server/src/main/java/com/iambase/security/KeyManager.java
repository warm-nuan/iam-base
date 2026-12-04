package com.iambase.security;

import com.iambase.config.IamProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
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
        Files.writeString(path, "-----BEGIN " + type + "-----\n" + base64 + "\n-----END " + type + "-----\n");
    }
}
