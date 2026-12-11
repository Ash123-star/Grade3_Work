package cn.workpanel.module.review.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.review.application.ReviewFallbackService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/employees/{applicant}/review-fallback")
public class ReviewFallbackController {
    private final ReviewFallbackService service;
    public ReviewFallbackController(ReviewFallbackService service){this.service=service;}
    /** 指定公司管理账号查询员工非CRM后备审核人；只读幂等，未配置version=0；403越权/404跨公司。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="review_fallback_get")
    @GetMapping public Object get(HttpServletRequest request,@PathVariable String applicant){return service.get(Actor.current(request),applicant);}
    /** 指定管理账号保存reviewerId/version/reason，空编号取消后备；旧版本409、非法人员400。
     * 同事务恢复待分派申请；不改变CRM、成员确认和交付专用审核规则，不授予业务操作权限。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="review_fallback_save")
    @PutMapping public Object save(HttpServletRequest request,@PathVariable String applicant,@RequestBody Map<String,Object> body){return service.save(Actor.current(request),applicant,body);}
}
