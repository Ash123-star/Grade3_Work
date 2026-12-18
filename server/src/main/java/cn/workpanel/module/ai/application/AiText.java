package cn.workpanel.module.ai.application;

import cn.workpanel.core.ApiError;
import cn.workpanel.core.Business;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared sanitization and structured-output validation helpers for AI memory/development modules. */
public final class AiText {
    private AiText() {}

    public static String sanitize(String s) {
        return s.replaceAll("(?i)(password|密码|api[_-]?key|密钥|token)\\s*[:：=]\\s*\\S+", "[已隐藏敏感信息]")
            .replaceAll("(?<![0-9])1[3-9][0-9]{9}(?![0-9])", "[已隐藏手机号]");
    }

    public static List<Map<String, Object>> maps(Map<String, Object> m, String key, int max) {
        if (!(m.get(key) instanceof List<?> list) || list.size() > max) {
            throw ApiError.bad("AI_SCHEMA", "AI 结构无效");
        }
        var result = new ArrayList<Map<String, Object>>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?>)) {
                throw ApiError.bad("AI_SCHEMA", "AI 结构无效");
            }
            @SuppressWarnings("unchecked")
            var row = (Map<String, Object>) item;
            result.add(row);
        }
        return result;
    }

    public static void validateRefs(Map<String, Object> m, Set<String> allowed, boolean required) {
        var ids = Business.strings(m, "sourceIds");
        if (required && ids.isEmpty() || !allowed.containsAll(ids)) {
            throw ApiError.bad("AI_SOURCE", "AI 来源无效");
        }
    }
}
