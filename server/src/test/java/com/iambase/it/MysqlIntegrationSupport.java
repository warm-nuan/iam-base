package com.iambase.it;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.containers.MySQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 集成测试基类：整个应用（真实 Spring 上下文、拦截器、切面、Mapper SQL、迁移与种子）
 * 跑在一个临时 MySQL 容器上，通过 MockMvc 发请求。
 *
 * <p>容器在同一个 JVM 内由各测试类共享（首个用例启动一次，Ryuk 在 JVM 退出后回收）。
 * 镜像固定 mysql:8.0，与 docker-compose 一致；首次运行需要本机能拉到该镜像。
 * 本机没有 Docker 时，继承本类的测试整体跳过而不是报错——`mvn test` 仍可在没有容器的
 * 机器上跑单元测试，但那也意味着数据库相关的用例没有被执行。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class MysqlIntegrationSupport {

    static final MySQLContainer<?> MYSQL = startMySql();

    private static final Path KEYS_DIR = createKeysDir();

    private static MySQLContainer<?> startMySql() {
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            return null; // 没有 Docker：由 @Testcontainers(disabledWithoutDocker) 跳过全部子类
        }
        MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0");
        mysql.start();
        return mysql;
    }

    private static Path createKeysDir() {
        try {
            return Files.createTempDirectory("iam-it-keys");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 没有 Docker 时 MYSQL 为 null：此时子类已被整体跳过，不会走到这里 */
    @DynamicPropertySource
    static void containerDataSource(DynamicPropertyRegistry registry) {
        if (MYSQL == null) {
            return;
        }
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        // 签名密钥落到临时目录：不读也不写仓库里 config/keys 的开发密钥
        registry.add("iam.keys-dir", () -> KEYS_DIR.toString());
    }
}
