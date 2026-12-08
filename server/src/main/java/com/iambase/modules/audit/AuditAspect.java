package com.iambase.modules.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.iambase.common.ClientIps;
import com.iambase.modules.system.entity.SysAuditLog;
import com.iambase.modules.system.mapper.SysAuditLogMapper;
import com.iambase.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Aspect
@Component
public class AuditAspect {

    /**
     * 字段名含这些词即视为敏感（不区分大小写）。引入新的敏感字段名时在这里加词。
     * 按子串匹配、宁可多脱敏：accessToken / smsCode / client_secret 这类驼峰、下划线写法一并命中。
     */
    static final Pattern SENSITIVE = Pattern.compile("password|token|secret|code", Pattern.CASE_INSENSITIVE);

    /** 敏感字段的替换值 */
    static final String MASK = "***";

    private final SysAuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    public AuditAspect(SysAuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint pjp, AuditLog auditLog) throws Throwable {
        boolean success = true;
        String error = null;
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            success = false;
            error = t.getMessage();
            throw t;
        } finally {
            save(pjp, auditLog, success, error);
        }
    }

    private void save(ProceedingJoinPoint pjp, AuditLog auditLog, boolean success, String error) {
        try {
            SysAuditLog entity = new SysAuditLog();
            entity.setModule(auditLog.module());
            entity.setAction(auditLog.action());
            entity.setStatus(success ? 1 : 0);

            AuthContext.Principal principal = AuthContext.get();
            if (principal != null) {
                entity.setUserId(principal.userId());
                entity.setUsername(principal.username() == null ? "" : principal.username());
            }

            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest request = attrs.getRequest();
                entity.setMethod(request.getMethod());
                entity.setUri(request.getRequestURI());
                entity.setIp(ClientIps.from(request));
            }

            String detail = serializeArgs(pjp.getArgs(), Set.of(auditLog.unmasked()));
            if (!success && error != null) {
                detail = (detail.isBlank() ? "" : detail + " | ") + "error: " + error;
            }
            if (detail.length() > 1000) {
                detail = detail.substring(0, 1000);
            }
            entity.setDetail(detail);

            auditLogMapper.insert(entity);
        } catch (Exception ignored) {
            // 审计失败不影响业务
        }
    }

    private String serializeArgs(Object[] args, Set<String> unmasked) {
        StringBuilder sb = new StringBuilder("[");
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            if (arg instanceof ServletRequest || arg instanceof ServletResponse) {
                // 请求 / 响应对象不是业务入参：序列化它会把请求头（含 Authorization）、
                // 全部查询参数一并写进审计明细，还可能顺带创建会话
                sb.append(arg.getClass().getSimpleName()).append(",");
                continue;
            }
            try {
                // 先解析成树再按字段名脱敏：正则只能盖住「"key":"字符串值」这一种形态，
                // 数字 / 布尔 / 嵌套对象形式的敏感值会原样漏出去
                JsonNode node = objectMapper.valueToTree(arg);
                mask(node, unmasked);
                sb.append(objectMapper.writeValueAsString(node)).append(",");
            } catch (Exception e) {
                sb.append(arg.getClass().getSimpleName()).append(",");
            }
        }
        if (sb.length() > 1) {
            sb.setLength(sb.length() - 1);
        }
        return sb.append("]").toString();
    }

    /** 递归脱敏：字段名命中关键词就整值替换，不论值是字符串、数字还是嵌套结构 */
    static void mask(JsonNode node) {
        mask(node, Set.of());
    }

    /** @param unmasked 接口声明可以如实记录的字段名（完全同名才放行；嵌套层级里同名字段一并放行） */
    static void mask(JsonNode node, Set<String> unmasked) {
        if (node instanceof ObjectNode object) {
            List<String> fields = new ArrayList<>();
            object.fieldNames().forEachRemaining(fields::add);
            for (String field : fields) {
                if (SENSITIVE.matcher(field).find() && !unmasked.contains(field)) {
                    object.put(field, MASK);
                } else if (unmasked.contains(field)) {
                    // 放行的字段原样保留，不再深入（它按约定是个普通标量）
                } else {
                    mask(object.get(field), unmasked);
                }
            }
        } else if (node instanceof ArrayNode array) {
            array.forEach(item -> mask(item, unmasked));
        }
    }
}
