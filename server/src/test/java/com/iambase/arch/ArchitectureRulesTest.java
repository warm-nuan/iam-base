package com.iambase.arch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.baomidou.mybatisplus.annotation.TableName;
import com.iambase.bootstrap.DataSeeder;
import com.iambase.config.IamProperties;
import com.iambase.config.WebConfig;
import com.iambase.modules.audit.AuditLog;
import com.iambase.security.AuthInterceptor;
import com.iambase.security.PasswordChangeExempt;
import com.iambase.security.RequiresPermission;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 把 AGENTS.md 里的架构红线固化成可执行的检查。路由与拦截器规则都取自真实代码
 * （RequestMappingHandlerMapping 解析出的 handler、WebConfig 注册的拦截器），而不是另抄一份。
 *
 * <ul>
 *   <li>/api/admin 下的接口：要么带 @RequiresPermission，要么在拦截器放行名单里，二者恰居其一</li>
 *   <li>管理端的写操作必须带 @AuditLog</li>
 *   <li>/api/member 下永不出现 @RequiresPermission（会员域没有 RBAC）</li>
 *   <li>@RequiresPermission 的标识必须是 module:action 形状，且在种子里登记过（否则无从授权）</li>
 *   <li>放行名单不得残留已经不存在的路径</li>
 * </ul>
 */
class ArchitectureRulesTest {

    private static final Pattern PERM_FORMAT = Pattern.compile("^[a-z]+:[a-zA-Z]+$");
    private static final String ADMIN = "/api/admin";
    private static final String MEMBER = "/api/member";

    /** 一个接口映射：完整路由模式、允许的方法、以及 handler 上的注解 */
    private record Endpoint(String pattern, Set<HttpMethod> methods, String permission,
                            AuditLog audit, boolean passwordChangeExempt) {
        boolean gated() {
            return permission != null;
        }

        boolean audited() {
            return audit != null;
        }

        /** 只读接口（仅 GET / HEAD）；方法不受限的映射按「可能写」处理 */
        boolean readOnly() {
            return !methods.isEmpty() && methods.stream()
                    .allMatch(m -> m == HttpMethod.GET || m == HttpMethod.HEAD);
        }
    }

    private static List<Endpoint> endpoints;
    private static MappedInterceptor interceptor;
    private static Set<String> seededPerms;

    @BeforeAll
    static void collect() throws Exception {
        endpoints = handlerMethods();
        interceptor = interceptor();
        seededPerms = seededPermissions();
    }

    // ────────────────────────── 取自真实代码的输入 ──────────────────────────

    private static List<Endpoint> handlerMethods() {
        List<Class<?>> controllers = new ArrayList<>();
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        for (var definition : scanner.findCandidateComponents("com.iambase")) {
            if (definition instanceof AnnotatedBeanDefinition) {
                try {
                    controllers.add(Class.forName(definition.getBeanClassName()));
                } catch (ClassNotFoundException e) {
                    throw new IllegalStateException(e);
                }
            }
        }

        StaticWebApplicationContext context = new StaticWebApplicationContext();
        for (Class<?> controller : controllers) {
            context.getBeanFactory().registerSingleton(controller.getName(), Mockito.mock(controller));
        }
        context.refresh();
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(context);
        mapping.afterPropertiesSet();

        List<Endpoint> result = new ArrayList<>();
        mapping.getHandlerMethods().forEach((info, handler) -> {
            for (String pattern : info.getPatternValues()) {
                RequiresPermission permission = handler.getMethodAnnotation(RequiresPermission.class);
                if (permission == null) {
                    permission = AnnotatedElementUtils.findMergedAnnotation(
                            handler.getBeanType(), RequiresPermission.class);
                }
                Set<HttpMethod> methods = info.getMethodsCondition().getMethods().stream()
                        .map(org.springframework.web.bind.annotation.RequestMethod::asHttpMethod)
                        .collect(Collectors.toSet());
                result.add(new Endpoint(pattern, methods,
                        permission == null ? null : permission.value(),
                        handler.getMethodAnnotation(AuditLog.class),
                        handler.hasMethodAnnotation(PasswordChangeExempt.class)));
            }
        });
        return List.copyOf(result);
    }

    @SuppressWarnings("unchecked")
    private static MappedInterceptor interceptor() {
        InterceptorRegistry registry = new InterceptorRegistry();
        new WebConfig(Mockito.mock(AuthInterceptor.class), new IamProperties()).addInterceptors(registry);
        List<Object> interceptors =
                (List<Object>) ReflectionTestUtils.invokeMethod(registry, "getInterceptors");
        assertEquals(1, interceptors.size(), "只应注册一个认证拦截器");
        return (MappedInterceptor) interceptors.get(0);
    }

    /** 种子菜单行：{id, parentId, name, type, path, component, perms, icon, sort} */
    private static List<Object[]> seededMenus() throws Exception {
        Field menus = DataSeeder.class.getDeclaredField("MENUS");
        menus.setAccessible(true);
        return List.of((Object[][]) menus.get(null));
    }

    private static Set<String> seededPermissions() throws Exception {
        Set<String> perms = new TreeSet<>();
        for (Object[] row : seededMenus()) {
            String permsCell = (String) row[6];
            if (permsCell != null && !permsCell.isBlank()) {
                perms.add(permsCell);
            }
        }
        return perms;
    }

    private static final AntPathMatcher PATH = new AntPathMatcher();

    private static boolean intercepts(String method, String pattern) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, pattern);
        ServletRequestPathUtils.parseAndCache(request);
        return interceptor.matches(request);
    }

    private static boolean coveredByIdentityDomains(String pattern) {
        for (String include : interceptor.getIncludePathPatterns()) {
            if (PATH.match(include, pattern)) {
                return true;
            }
        }
        return false;
    }

    // ────────────────────────── 规则 ──────────────────────────

    @Test
    void theScanActuallyFoundTheApi() {
        assertTrue(endpoints.size() >= 40, "只扫到 " + endpoints.size() + " 个接口映射，扫描方式可能失效");
        assertTrue(endpoints.stream().anyMatch(e -> e.pattern().equals("/api/admin/auth/login")));
        assertTrue(endpoints.stream().anyMatch(e -> e.pattern().equals("/api/member/auth/me")));
        assertEquals(List.of(ADMIN + "/**", MEMBER + "/**"), List.of(interceptor.getIncludePathPatterns()));
    }

    @Test
    void everyAdminEndpointIsPermissionGatedOrExplicitlyPublic() {
        List<String> ungated = new ArrayList<>();
        for (Endpoint endpoint : endpoints) {
            if (!endpoint.pattern().startsWith(ADMIN)) {
                continue;
            }
            boolean intercepted = intercepts("GET", endpoint.pattern());
            // 免登录的接口不得带权限点：放行之后没有登录者，标了也没人校验，只会误导维护者
            assertFalse(!intercepted && endpoint.gated(),
                    endpoint.pattern() + " 被拦截器放行，却标了 @RequiresPermission");
            // 带权限点的接口必须经过拦截器：否则 AuthContext 为空，权限检查根本不会执行
            assertFalse(endpoint.gated() && !intercepted,
                    endpoint.pattern() + " 标了 @RequiresPermission，却被拦截器放行了");
            if (!endpoint.gated()) {
                ungated.add(endpoint.pattern());
            }
        }
        // 未设权限点的管理端入口只有这四个：都是「本来就没有 access token」或「改密流程自身」
        assertEquals(new TreeSet<>(List.of(ADMIN + "/auth/login", ADMIN + "/auth/refresh",
                        ADMIN + "/auth/logout", ADMIN + "/auth/me", ADMIN + "/auth/menus",
                        ADMIN + "/auth/profile", ADMIN + "/auth/password")),
                new TreeSet<>(ungated), "新增不带权限点的管理端接口前，请先确认它该不该公开 / 该不该只对本人开放");
    }

    @Test
    void authenticatedAdminEndpointsWithoutAPermissionPointServeThePasswordChangeFlow() {
        // 账号带 must_change_pwd=1 时其余接口一律 4003：本人信息 / 菜单 / 改密相关的接口必须豁免，
        // 否则被强制改密的用户连改密都做不了
        for (Endpoint endpoint : endpoints) {
            if (endpoint.pattern().startsWith(ADMIN) && !endpoint.gated() && intercepts("GET", endpoint.pattern())) {
                assertTrue(endpoint.passwordChangeExempt(),
                        endpoint.pattern() + " 需要登录但不设权限点：应标 @PasswordChangeExempt");
            }
        }
    }

    @Test
    void everyAdminMutationIsAudited() {
        List<String> missing = endpoints.stream()
                .filter(e -> e.pattern().startsWith(ADMIN))
                .filter(Endpoint::gated)
                .filter(e -> !e.readOnly())
                .filter(e -> !e.audited())
                .map(Endpoint::pattern)
                .toList();
        assertEquals(List.of(), missing, "管理端的写操作必须标 @AuditLog(module, action)");
    }

    @Test
    void auditEntriesAreLabelledAndDistinct() {
        // 审计页按模块 / 操作筛选：标签不能为空，同一模块下的操作名也不能重复
        List<String> labels = endpoints.stream().filter(Endpoint::audited)
                .map(e -> e.audit().module() + " / " + e.audit().action())
                .toList();
        assertTrue(labels.size() >= 15, "带审计的写操作数量异常: " + labels.size());
        for (String label : labels) {
            assertFalse(label.isBlank() || label.contains(" /  ") || label.startsWith(" / "), "审计标签为空: " + label);
        }
        assertEquals(labels.size(), new java.util.HashSet<>(labels).size(), "同一模块下的操作名重复");
    }

    @Test
    void theMemberDomainHasNoRbac() {
        List<String> violating = endpoints.stream()
                .filter(e -> e.pattern().startsWith(MEMBER))
                .filter(Endpoint::gated)
                .map(Endpoint::pattern)
                .toList();
        assertEquals(List.of(), violating,
                "会员域没有角色与菜单：VIP / 等级 / 分组是业务属性，放到业务表里，不要加 @RequiresPermission");
    }

    @Test
    void publicEntryPointsAreExactlyTheExcludedOnes() {
        // 放行名单里每一条都必须仍然对应真实接口：残留的路径会把日后同名的接口悄悄变成免登录
        Set<String> excluded = endpoints.stream()
                .filter(e -> coveredByIdentityDomains(e.pattern()))
                .filter(e -> !intercepts("GET", e.pattern()))
                .map(Endpoint::pattern)
                .collect(Collectors.toCollection(TreeSet::new));

        for (String exclude : interceptor.getExcludePathPatterns()) {
            assertTrue(excluded.stream().anyMatch(pattern -> PATH.match(exclude, pattern)),
                    "拦截器放行名单里有已不存在的路径: " + exclude);
        }
        assertFalse(excluded.isEmpty());

        // 放行的全是登录 / 注册 / 刷新 / 登出 / 发短信这类入口，且不得带权限点
        for (String pattern : excluded) {
            assertTrue(pattern.matches("^/api/(admin|member)/auth/(login.*|register|refresh|logout|sms/send)$"),
                    "被放行的接口不在预期的入口范围内: " + pattern);
            assertTrue(endpoints.stream().filter(e -> e.pattern().equals(pattern)).noneMatch(Endpoint::gated),
                    pattern + " 被放行却标了 @RequiresPermission：标了也没人校验");
        }
    }

    @Test
    void permissionIdentifiersAreWellFormedAndGrantable() {
        Set<String> used = endpoints.stream().filter(Endpoint::gated)
                .map(Endpoint::permission).collect(Collectors.toCollection(TreeSet::new));
        assertTrue(used.size() >= 20, "只找到 " + used.size() + " 个权限标识，扫描可能失效");

        for (String perm : used) {
            assertTrue(PERM_FORMAT.matcher(perm).matches(), "权限标识应为 module:action: " + perm);
            // 标识必须能在菜单管理里授出去（种子里的按钮行），否则除超管外没人能用这个接口
            assertTrue(seededPerms.contains(perm),
                    perm + " 在代码里被 @RequiresPermission 引用，但没有对应的种子按钮行");
        }
        assertEquals(used, seededPerms, "种子里的权限点与代码里引用的应当一一对应（多出的授了也没用，缺的授不了）");
    }

    @Test
    void secretFieldsOnEntitiesAreNeverSerialized() throws Exception {
        // 实体经常被直接放进 R<T> 返回：口令类字段必须 @JsonIgnore，否则一次顺手就把它发给了前端
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(TableName.class));
        List<String> violations = new ArrayList<>();
        for (var definition : scanner.findCandidateComponents("com.iambase")) {
            Class<?> entity = Class.forName(definition.getBeanClassName());
            for (Field field : entity.getDeclaredFields()) {
                if (!field.isSynthetic() && !Modifier.isStatic(field.getModifiers())
                        && field.getName().matches("(?i).*(password|credential|secret|privatekey).*")
                        && !field.isAnnotationPresent(JsonIgnore.class)) {
                    violations.add(entity.getSimpleName() + "." + field.getName());
                }
            }
        }
        assertEquals(List.of(), violations, "实体里的敏感字段缺少 @JsonIgnore");
    }

    @Test
    void seededPagesHaveAViewFileAndAnEnglishMenuLabel() throws Exception {
        // 「新增页面四步」里落在前端的两步：组件文件存在、英文语言包按路由 path 配了菜单名
        Path views = Path.of("..", "web", "src", "views");
        Path englishPack = Path.of("..", "web", "src", "i18n", "en-US.ts");
        Assumptions.assumeTrue(Files.isDirectory(views) && Files.isRegularFile(englishPack),
                "工作目录里找不到前端源码，跳过");
        String english = Files.readString(englishPack);
        List<String> pages = new ArrayList<>();

        for (Object[] row : seededMenus()) {
            String path = (String) row[4];
            if (((Integer) row[3]) == 2) {
                pages.add(path);
                String component = (String) row[5];
                assertTrue(Files.isRegularFile(views.resolve(component + ".vue")),
                        "种子页面 " + path + " 的组件不存在: web/src/views/" + component + ".vue");
            }
            if (!path.isBlank()) {
                assertTrue(english.contains("'" + path + "':"),
                        "en-US.ts 的 menus 里缺少 '" + path + "'：英文界面会退回显示数据库里的中文名");
            }
        }
        assertTrue(pages.size() >= 7, "种子页面数量异常: " + pages);
    }

    @Test
    void signingKeysAreIgnoredByVersionControl() throws Exception {
        Path gitignore = Path.of("..", ".gitignore");
        // 从仓库根目录或 IDE 里运行时路径不同：找不到 .gitignore 时跳过，不误报
        Assumptions.assumeTrue(Files.isRegularFile(gitignore));
        List<String> lines = Files.readAllLines(gitignore);
        assertTrue(lines.stream().map(String::trim).collect(Collectors.toSet()).contains("server/config/keys/"),
                ".gitignore 必须忽略 server/config/keys/：泄露的密钥对可以伪造任意 token");
    }
}
