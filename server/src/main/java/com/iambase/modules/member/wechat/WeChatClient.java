package com.iambase.modules.member.wechat;

import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * 微信小程序 code2session。appid/secret 走 iam.wechat.* 配置；
 * 未配置时调用会得到明确的业务错误。
 */
@Component
public class WeChatClient {

    public record Session(String openid, String unionid) {}

    private final IamProperties props;
    private final RestClient restClient = RestClient.create();

    public WeChatClient(IamProperties props) {
        this.props = props;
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
            body = restClient.get().uri(url).retrieve().body(Map.class);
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
