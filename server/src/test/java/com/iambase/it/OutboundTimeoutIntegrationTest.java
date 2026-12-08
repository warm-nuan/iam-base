package com.iambase.it;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 出站 HTTP 超时。微信登录用的 RestClient.Builder 由 Spring Boot 自动配置，
 * 这里验证 application.yml 的 spring.http.client.* 确实作用在它上面：
 * 上游挂住不回时，请求要在 read-timeout（5s）上放弃，而不是无限期占着线程。
 */
class OutboundTimeoutIntegrationTest extends MysqlIntegrationSupport {

    @Autowired
    private RestClient.Builder restClientBuilder;

    @Test
    void aHungUpstreamIsGivenUpOnAfterTheConfiguredReadTimeout() throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/slow", exchange -> {
            long until = System.nanoTime() + 30L * 1_000_000_000L;
            while (!stop.get() && System.nanoTime() < until) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/slow";
            RestClient client = restClientBuilder.build(); // 与 WeChatClient 拿到的是同一个配置

            long started = System.nanoTime();
            assertThrows(ResourceAccessException.class, () -> client.get().uri(url).retrieve().body(String.class));
            long elapsedMillis = (System.nanoTime() - started) / 1_000_000L;

            assertTrue(elapsedMillis >= 4_000, "太早就失败了，不是读超时在起作用: " + elapsedMillis + "ms");
            assertTrue(elapsedMillis < 8_000, "没有在 read-timeout 附近放弃: " + elapsedMillis + "ms");
        } finally {
            stop.set(true);
            server.stop(0);
        }
    }
}
