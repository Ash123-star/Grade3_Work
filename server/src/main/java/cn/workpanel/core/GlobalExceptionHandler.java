package cn.workpanel.core;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler({org.springframework.web.servlet.resource.NoResourceFoundException.class, org.springframework.web.servlet.NoHandlerFoundException.class})
    public ResponseEntity<?> missing(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(404).body(body("NOT_FOUND", "接口不存在", r));
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> unsupported(Exception e,HttpServletRequest request){
        return ResponseEntity.status(405).body(body("METHOD_NOT_ALLOWED","此接口不支持该请求方式",request));
    }

    @ExceptionHandler(org.springframework.web.context.request.async.AsyncRequestNotUsableException.class)
    public void disconnected() {
        /* 客户端断开 SSE 后响应已不可写，不尝试再写 JSON 错误。 */
    }

    @ExceptionHandler(org.springframework.web.context.request.async.AsyncRequestTimeoutException.class)
    public ResponseEntity<?> timeout(HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        // SSE按约定定时结束后由客户端重连；已提交的流不能再用JSON转换器写错误响应。
        if (response.isCommitted()
            || org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE.equals(response.getContentType())
            || (response.getContentType() != null && response.getContentType().startsWith("text/event-stream;"))) {
            return null;
        }
        return ResponseEntity.status(503).body(body("REQUEST_TIMEOUT", "请求处理超时，请稍后重试", request));
    }

    @ExceptionHandler(ApiError.class)
    public ResponseEntity<?> business(ApiError e, HttpServletRequest r) {
        var response = ResponseEntity.status(e.status);
        if (e.retryAfterSeconds != null) response.header("Retry-After", e.retryAfterSeconds.toString());
        return response.body(body(e.code, e.getMessage(), r));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> integrity(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(409).body(body("DATA_CONFLICT", "唯一性或关联约束冲突", r));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class, IllegalArgumentException.class, ServletRequestBindingException.class})
    public ResponseEntity<?> malformed(Exception e, HttpServletRequest r) {
        return ResponseEntity.badRequest().body(body("INVALID_REQUEST", "请求格式无效", r));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> tooLarge(Exception e, HttpServletRequest r) {
        return ResponseEntity.status(413).body(body("FILE_TOO_LARGE", "文件超过 10MB 限制", r));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> other(Exception e, HttpServletRequest r) {
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class).error("请求失败 traceId={} exception={}", r.getAttribute("traceId"), e.getClass().getSimpleName());
        return ResponseEntity.status(500).body(body("INTERNAL_ERROR", "服务暂时不可用", r));
    }

    public static Map<String, Object> body(String code, String message, HttpServletRequest r) {
        return Map.of("code", code, "message", message, "traceId", String.valueOf(r.getAttribute("traceId")));
    }
}
