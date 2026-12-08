package com.iambase.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 密码强度规则的前后端同构：前端 web/src/utils/password.ts 与后端 {@link StrongPassword}
 * 各自跑同一份用例表（web/tests/fixtures/password-strength.json），结论必须一致，
 * 否则会出现「前端校验放行、提交后被后端拒绝」。
 */
class PasswordStrengthContractTest {

    private static final Path FIXTURE = Path.of("..", "web", "tests", "fixtures", "password-strength.json");

    @TestFactory
    Stream<DynamicTest> frontendAndBackendAgreeOnEveryCase() throws Exception {
        // 只检出 server/ 时没有前端目录：跳过
        Assumptions.assumeTrue(Files.isRegularFile(FIXTURE), "找不到共用用例表: " + FIXTURE);
        JsonNode cases = new ObjectMapper().readTree(FIXTURE.toFile()).path("cases");
        assertTrue(cases.size() >= 15, "用例表被删得只剩 " + cases.size() + " 条");

        List<JsonNode> rows = StreamSupport.stream(cases.spliterator(), false).toList();
        return rows.stream().map(row -> DynamicTest.dynamicTest(
                row.path("password").asText().replaceAll(".", "*") + " → " + row.path("strong").asBoolean(),
                () -> {
                    StrongPassword.Validator validator = new StrongPassword.Validator();
                    boolean actual = validator.isValid(row.path("password").asText(), null);
                    assertEquals(row.path("strong").asBoolean(), actual, row.path("why").asText());
                }));
    }
}
