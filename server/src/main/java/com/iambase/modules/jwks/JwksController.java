package com.iambase.modules.jwks;

import com.iambase.security.KeyManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 公钥端点。外部服务（如 Python agent 服务）从这里拿公钥，
 * 即可本地验签 JWT，无需每个请求回调基座。
 */
@RestController
public class JwksController {

    private final KeyManager keyManager;

    public JwksController(KeyManager keyManager) {
        this.keyManager = keyManager;
    }

    @GetMapping("/.well-known/jwks.json")
    public Map<String, Object> jwks() {
        return keyManager.jwkSet().toJSONObject();
    }
}
