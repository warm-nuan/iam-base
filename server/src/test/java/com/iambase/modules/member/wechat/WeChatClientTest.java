package com.iambase.modules.member.wechat;

import com.iambase.common.BizException;
import com.iambase.config.IamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 微信 code2session：参数拼装、未配置即拒、网关各种应答到业务异常的映射 */
class WeChatClientTest {

    private static final String APPID = "wx1234567890abcdef";
    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final String ENDPOINT = "https://api.weixin.qq.com/sns/jscode2session";

    private final IamProperties props = new IamProperties();
    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
    }

    private WeChatClient configured() {
        props.getWechat().setAppid(APPID);
        props.getWechat().setSecret(SECRET);
        return new WeChatClient(props, builder);
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    @Test
    void unconfiguredWechatIsRefusedBeforeAnyNetworkCall() {
        assertEquals("wechat.notConfigured", keyOf(() -> new WeChatClient(props, builder).code2session("c")));

        props.getWechat().setAppid(APPID); // 只配了 appid
        assertEquals("wechat.notConfigured", keyOf(() -> new WeChatClient(props, builder).code2session("c")));

        props.getWechat().setAppid("");
        props.getWechat().setSecret(SECRET); // 只配了 secret
        assertEquals("wechat.notConfigured", keyOf(() -> new WeChatClient(props, builder).code2session("c")));

        server.verify(); // 没有发出任何请求
    }

    @Test
    void exchangeSendsConfiguredCredentialsAndReturnsTheSession() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andExpect(queryParam("appid", APPID))
                .andExpect(queryParam("secret", SECRET))
                .andExpect(queryParam("js_code", "the-code"))
                .andExpect(queryParam("grant_type", "authorization_code"))
                .andRespond(withSuccess("{\"openid\":\"o-123\",\"unionid\":\"u-9\",\"session_key\":\"sk\"}",
                        MediaType.APPLICATION_JSON));

        WeChatClient.Session session = configured().code2session("the-code");

        assertEquals("o-123", session.openid());
        assertEquals("u-9", session.unionid());
        server.verify();
    }

    @Test
    void unionidIsOptional() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"openid\":\"o-123\",\"session_key\":\"sk\"}", MediaType.APPLICATION_JSON));

        WeChatClient.Session session = configured().code2session("c");

        assertEquals("o-123", session.openid());
        assertNull(session.unionid());
    }

    @Test
    void anExplicitZeroErrcodeIsStillASuccess() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"errcode\":0,\"errmsg\":\"ok\",\"openid\":\"o-1\"}", MediaType.APPLICATION_JSON));

        assertEquals("o-1", configured().code2session("c").openid());
    }

    @Test
    void gatewayErrorsMapToLoginFailureWithTheGatewayMessage() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"errcode\":40029,\"errmsg\":\"invalid code\"}", MediaType.APPLICATION_JSON));

        BizException e = assertThrows(BizException.class, () -> configured().code2session("bad"));

        assertEquals("wechat.loginFailed", e.getMsgKey());
        assertEquals("invalid code", e.getArgs()[0], "原始错误要作为词条参数带给前端");
        assertTrue(e.getMessage().contains("invalid code"));
    }

    @Test
    void transportFailuresMapToApiError() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT))).andRespond(withServerError());

        assertEquals("wechat.apiError", keyOf(() -> configured().code2session("c")));
    }

    @Test
    void emptyResponsesAndResponsesWithoutAnOpenidAreRejected() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"session_key\":\"sk\"}", MediaType.APPLICATION_JSON));
        assertEquals("wechat.noOpenid", keyOf(() -> configured().code2session("c")));

        server.reset();
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT))).andRespond(withSuccess());
        assertEquals("wechat.noResponse", keyOf(() -> configured().code2session("c")));

        server.reset();
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"openid\":\"  \"}", MediaType.APPLICATION_JSON));
        assertEquals("wechat.noOpenid", keyOf(() -> configured().code2session("c")));
    }

    @Test
    void specialCharactersSurviveTheRoundTripToTheGateway() {
        // 保留字符必须恰好编码一次：uri(String) 会把拼好的 URL 当 URI 模板再编码一遍，
        // "=" 会从 %3D 变成 %253D，网关解出来就不是原值了。
        // MockRestServiceServer 比较的是未经解码的原始查询串，所以这里写编码后的形态
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(ENDPOINT)))
                .andExpect(queryParam("js_code", "AbC-_123%3D%3D"))
                .andExpect(queryParam("appid", APPID))
                .andRespond(withSuccess("{\"openid\":\"o-123\"}", MediaType.APPLICATION_JSON));

        assertEquals("o-123", configured().code2session("AbC-_123==").openid());
    }

    @Test
    void wiresWithTheAutoConfiguredRestClientBuilder() {
        // 生产装配：构造器依赖的 RestClient.Builder 由 Spring Boot 自动配置提供
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
                .withBean(IamProperties.class)
                .withBean(WeChatClient.class)
                .run(context -> {
                    assertNull(context.getStartupFailure(), "WeChatClient 应能由容器直接装配");
                    assertEquals(1, context.getBeansOfType(WeChatClient.class).size());
                });
    }
}
