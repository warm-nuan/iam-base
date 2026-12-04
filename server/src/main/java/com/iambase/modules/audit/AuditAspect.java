package com.iambase.modules.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.regex.Pattern;

@Aspect
@Component
public class AuditAspect {

    private static final Pattern SENSITIVE = Pattern.compile(
            "(\"[^\"]*(?i:password|token|secret|code)[^\"]*\"\\s*:\\s*)\"[^\"]*\"");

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
                entity.setIp(clientIp(request));
            }

            String detail = serializeArgs(pjp.getArgs());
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

    private String serializeArgs(Object[] args) {
        StringBuilder sb = new StringBuilder("[");
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            try {
                String json = objectMapper.writeValueAsString(arg);
                sb.append(SENSITIVE.matcher(json).replaceAll("$1\"***\"")).append(",");
            } catch (Exception e) {
                sb.append(arg.getClass().getSimpleName()).append(",");
            }
        }
        if (sb.length() > 1) {
            sb.setLength(sb.length() - 1);
        }
        return sb.append("]").toString();
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
