package cn.workpanel.module.review.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.review.application.ReviewFallbackService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** Company fallback reviewer for non-CRM requests; all operations are ADMIN-only. */
@RestController
@RequestMapping("/api/reviews/fallback-reviewer")
public class ReviewFallbackController {
    private final ReviewFallbackService service;
    public ReviewFallbackController(ReviewFallbackService service) { this.service = service; }

    /** 读取本公司后备审核人配置及可选人员；仅 ADMIN，未配置返回 version=0。 */
    @GetMapping @Operation(operationId = "review_fallback_get")
    public Object get(HttpServletRequest request) { return service.get(Actor.current(request)); }

    /** 读取有审核资格的本公司在职人员候选；仅 ADMIN，只读幂等。 */
    @GetMapping("/candidates") @Operation(operationId = "review_fallback_candidates")
    public Object candidates(HttpServletRequest request) { return service.candidates(Actor.current(request)); }

    /** 设置或清空本公司后备审核人；reviewerId 空串表示清空。version/reason 必填，旧版本409。
     * 配置立即生效并写审计，现有待分派申请在同一事务内重新路由；仅 ADMIN。 */
    @PutMapping @Operation(operationId = "review_fallback_update")
    public Object update(HttpServletRequest request, @RequestBody Map<String,Object> body) {
        return service.update(Actor.current(request), body);
    }
}
