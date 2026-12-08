package com.iambase.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final Messages messages;

    public GlobalExceptionHandler(Messages messages) {
        this.messages = messages;
    }

    @ExceptionHandler(BizException.class)
    public R<Void> handleBiz(BizException e) {
        // 带词条 key 的按请求语言输出，否则中文兜底
        return R.fail(e.getCode(), messages.resolve(e));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public R<Void> handleValid(MethodArgumentNotValidException e) {
        // 注解校验消息（@NotBlank 等）为代码内字面量，暂不进词条，原样拼接
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .orElse("参数错误");
        return R.fail(400, msg);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public R<Void> handleUnreadable(HttpMessageNotReadableException e) {
        return R.fail(400, messages.resolve(
                new BizException(400, "请求体格式错误", "common.bodyUnreadable")));
    }

    /**
     * 请求本身不合法（方法不支持、缺参数、类型不符、路由不存在、媒体类型不符）：
     * 归为 400。框架异常的 message 带着内部细节（转换器类名、路由模式），不透给调用方。
     */
    @ExceptionHandler({
            HttpRequestMethodNotSupportedException.class,
            ServletRequestBindingException.class,
            MissingServletRequestParameterException.class,
            MissingPathVariableException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMediaTypeNotSupportedException.class,
            HttpMediaTypeNotAcceptableException.class,
    })
    public R<Void> handleBadRequest(Exception e) {
        return R.fail(400, messages.resolve(new BizException(400, "请求不合法", "common.badRequest")));
    }

    /** 路由不存在（接口路径写错、静态资源缺失）：404，同样不回显框架的路由模式 */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public R<Void> handleNotFound(Exception e) {
        return R.fail(404, messages.resolve(new BizException(404, "接口不存在", "common.notFound")));
    }

    /** 唯一键冲突（并发下的重复提交）：不暴露约束名 / 表名 */
    @ExceptionHandler(DuplicateKeyException.class)
    public R<Void> handleDuplicate(DuplicateKeyException e) {
        return R.fail(400, messages.resolve(
                new BizException(400, "数据已存在，请刷新后重试", "common.duplicate")));
    }

    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public R<Void> handleClientGone(AsyncRequestNotUsableException e) {
        // 客户端已断开：响应写不回去，不是服务端故障，不必按错误记日志
        return R.fail(500, messages.resolve(
                new BizException(500, "系统异常，请稍后重试", "common.systemError")));
    }

    @ExceptionHandler(Exception.class)
    public R<Void> handleOther(Exception e) {
        // 堆栈只进服务端日志；返回给调用方的是固定文案——异常 message 里可能是
        // SQL 报错、mapper 文件路径、表列名等内部信息
        log.error("unhandled exception", e);
        return R.fail(500, messages.resolve(
                new BizException(500, "系统异常，请稍后重试", "common.systemError")));
    }
}
