package com.iambase.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 词条文件自身的守卫（约定见 AGENTS.md「新增词条 = 两个 properties 都加一行」）：
 * 中英词条 key 一致、英文词条不含 MessageFormat 引号、占位符可被格式化、
 * 代码里引用的 msgKey 在两个词条文件里都存在。
 */
class MessageBundlesTest {

    private static final Pattern KEY_LITERAL =
            Pattern.compile("\"(?<key>[a-z]+(?:\\.[a-zA-Z0-9]+)+)\"");

    private final Properties zh = load("messages.properties");
    private final Properties en = load("messages_en.properties");

    private static Properties load(String name) {
        try (var in = MessageBundlesTest.class.getClassLoader().getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("classpath 上找不到 " + name);
            }
            Properties props = new Properties();
            props.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            return props;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> keys(Properties props) {
        return new TreeSet<>(props.stringPropertyNames());
    }

    @Test
    void chineseAndEnglishBundlesDefineTheSameKeys() {
        Set<String> zhKeys = keys(zh);
        Set<String> enKeys = keys(en);
        assertFalse(zhKeys.isEmpty());
        assertEquals(zhKeys, enKeys, "中英词条 key 必须一一对应");
    }

    @Test
    void everyEntryHasANonBlankValue() {
        for (String key : keys(zh)) {
            assertFalse(zh.getProperty(key).isBlank(), key);
            assertFalse(en.getProperty(key).isBlank(), key);
        }
    }

    @Test
    void englishEntriesAvoidMessageFormatQuotes() throws Exception {
        // MessageFormat 把单个 ' 当引号：don't 会被吃掉一个字符，英文词条约定不写撇号
        for (String key : keys(en)) {
            assertFalse(en.getProperty(key).contains("'"), key + " 含撇号: " + en.getProperty(key));
        }
    }

    @Test
    void placeholdersAreBalancedAndChoiceHasBothBranches() {
        for (Properties bundle : List.of(zh, en)) {
            for (String key : keys(bundle)) {
                String value = bundle.getProperty(key);
                long opens = value.chars().filter(c -> c == '{').count();
                assertEquals(opens, value.chars().filter(c -> c == '}').count(), key + " 花括号不成对: " + value);
                if (value.contains("{") && value.contains("choice")) {
                    // 时长二选一：分钟分支 | 小时分支
                    assertTrue(value.contains("|"), key + " 的 choice 缺少分支分隔符: " + value);
                }
            }
        }
    }

    @Test
    void everyEntryIsFormattableWithNumericArgs() {
        // 所有带占位符的词条参数都是数字（次数 / 时长 / 0-1 标志）或权限标识；
        // 用一组全 1 的 Long 参数逐条格式化，占位符写错（如 {9}）会直接抛异常
        for (String key : keys(zh)) {
            formatQuietly(zh.getProperty(key), Locale.SIMPLIFIED_CHINESE, key);
            formatQuietly(en.getProperty(key), Locale.ENGLISH, key);
        }
        // 唯一带字符串参数的词条单独覆盖
        assertEquals("Permission denied: user:delete", new MessageFormat(
                en.getProperty("auth.noPermission"), Locale.ENGLISH).format(new Object[]{"user:delete"}));
    }

    private static void formatQuietly(String template, Locale locale, String key) {
        new MessageFormat(template, locale).format(new Object[]{1L, 1L, 1L, 1L, 1L, 1L, 1L, 1L});
    }

    @Test
    void everyMsgKeyUsedByCodeIsDefinedInBothBundles() throws IOException {
        Path root = Path.of("src/main/java");
        // 从仓库根目录运行时跳过（源码目录不在工作目录下）
        Assumptions.assumeTrue(Files.isDirectory(root), "找不到源码目录，跳过");

        Set<String> used = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher m = KEY_LITERAL.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    used.add(m.group("key"));
                }
            }
        }
        assertTrue(used.contains("auth.unauthenticated"), "未扫描到任何 msgKey");
        for (String key : used) {
            assertTrue(zh.containsKey(key), "messages.properties 缺少代码里用到的词条: " + key);
            assertTrue(en.containsKey(key), "messages_en.properties 缺少代码里用到的词条: " + key);
        }
    }

    @Test
    void everyDefinedKeyIsReferencedByCode() throws IOException {
        Path root = Path.of("src/main/java");
        Assumptions.assumeTrue(Files.isDirectory(root), "找不到源码目录，跳过");

        StringBuilder all = new StringBuilder();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                all.append(Files.readString(file, StandardCharsets.UTF_8)).append('\n');
            }
        }
        for (String key : keys(zh)) {
            assertTrue(all.toString().contains("\"" + key + "\""), "词条未被任何代码引用: " + key);
        }
    }
}
