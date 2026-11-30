package cn.workpanel.core;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

public class ApiError extends RuntimeException {
    public final int status;
    public final String code;
    public final Long retryAfterSeconds;

    public ApiError(int status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiError(int status, String code, String message, Long retryAfterSeconds) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static ApiError bad(String code, String message) {
        return new ApiError(400, code, message);
    }

    public static ApiError forbidden() {
        return new ApiError(403, "FORBIDDEN", "不在授权范围内");
    }

    public static ApiError notFound() {
        return new ApiError(404, "NOT_FOUND", "记录不存在");
    }

    public static ApiError conflict() {
        return new ApiError(409, "VERSION_CONFLICT", "版本已变化，请刷新后重试");
    }
}
