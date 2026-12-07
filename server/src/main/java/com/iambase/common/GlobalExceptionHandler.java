package com.iambase.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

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

    @ExceptionHandler(Exception.class)
    public R<Void> handleOther(Exception e) {
        log.error("unhandled exception", e);
        return R.fail(500, messages.resolve(
                new BizException(500, "系统异常: " + e.getMessage(), "common.systemError", e.getMessage())));
    }
}
