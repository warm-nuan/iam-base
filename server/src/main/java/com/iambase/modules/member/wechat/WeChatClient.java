package com.iambase.modules.member.wechat;

import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

/**
 * 微信小程序 code2session。appid/secret 走 iam.wechat.* 配置；
 * 未配置时调用会得到明确的业务错误。
 *
 * <p>HTTP 客户端由 Spring Boot 自动配置的 {@link RestClient.Builder} 构建（而不是在字段里
 * {@code RestClient.create()}）：这样全局的转换器 / 超时定制会生效，测试也能把它绑到桩服务器上。
 */
@Component
public class WeChatClient {

    public record Session(String openid, String unionid) {}

    private final IamProperties props;
    private final RestClient restClient;

    public WeChatClient(IamProperties props, RestClient.Builder restClientBuilder) {
        this.props = props;
        this.restClient = restClientBuilder.build();
    }

    public Session code2session(String code) {
        IamProperties.Wechat cfg = props.getWechat();
        if (cfg.getAppid().isBlank() || cfg.getSecret().isBlank()) {
            throw new BizException("未配置微信登录（iam.wechat.appid / secret）", "wechat.notConfigured");
        }
        String url = UriComponentsBuilder
                .fromUriString("https://api.weixin.qq.com/sns/jscode2session")
                .queryParam("appid", cfg.getAppid())
                .queryParam("secret", cfg.getSecret())
                .queryParam("js_code", code)
                .queryParam("grant_type", "authorization_code")
                .toUriString();
        Map<?, ?> body;
        try {
            // url 已由 UriComponentsBuilder 编码完毕：按现成的 URI 发送。
            // uri(String) 会把入参当 URI 模板再编码一遍，值里的 %3D 会变成 %253D
            body = restClient.get().uri(URI.create(url)).retrieve().body(Map.class);
        } catch (Exception e) {
            throw new BizException("微信接口调用失败: " + e.getMessage(), "wechat.apiError", e.getMessage());
        }
        if (body == null) {
            throw new BizException("微信接口无响应", "wechat.noResponse");
        }
        Integer errcode = (Integer) body.get("errcode");
        if (errcode != null && errcode != 0) {
            throw new BizException("微信登录失败: " + body.get("errmsg"), "wechat.loginFailed", String.valueOf(body.get("errmsg")));
        }
        String openid = (String) body.get("openid");
        if (openid == null || openid.isBlank()) {
            throw new BizException("微信登录失败: 未返回 openid", "wechat.noOpenid");
        }
        return new Session(openid, (String) body.get("unionid"));
    }
}
