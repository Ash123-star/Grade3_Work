package cn.workpanel.module.dashboard.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.organization.domain.EmployeeIdentity;
import cn.workpanel.module.auth.application.DefaultAuthApplicationService;
import cn.workpanel.module.dashboard.infrastructure.ProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.regex.Pattern;

/** 本人版本化资料维护与组织上级读取；结构化列优先于旧 JSONB 展示值。 */
@Service
public class ProfileService {
    private final ProfileRepository repository;
    public ProfileService(ProfileRepository repository) { this.repository=repository; }
    public Map<String,Object> get(Actor actor,String id) {
        var user=repository.user(actor,id,false);
        if(!actor.id().equals(id)&&!actor.global()&&!repository.ancestor(actor,id)) throw ApiError.forbidden();
        var result=new LinkedHashMap<>(DefaultAuthApplicationService.publicUser(user));
        for(String field:List.of("phone","email","gender","age")) result.put(field,user.get(field));
        result.put("gender",validGender(string(user.get("gender"))) ? user.get("gender") : null);
        result.put("age",EmployeeIdentity.age(user.get("id_card_number")));
        if(actor.id().equals(id)) { String card=string(user.get("id_card_number")); result.put("hasIdCard",card!=null); result.put("idCardMasked",card==null?null:card.substring(0,3)+"***********"+card.substring(14)); }
        result.put("employmentStartDate",user.get("employment_start_date"));
        var safeProfile=repository.json(user.get("profile"));safeProfile.remove("age");safeProfile.remove("年龄");safeProfile.remove("idCardNumber");safeProfile.remove("id_card_number");result.put("profile",safeProfile); result.put("viewingSelf",actor.id().equals(id));
        result.put("department",repository.unit("departments",actor.company(),user.get("department_id")));
        result.put("team",repository.unit("teams",actor.company(),user.get("team_id"))); return result;
    }
    @Transactional
    public Map<String,Object> update(Actor actor,Map<String,Object> body) {
        if(!actor.status().equals("ACTIVE")||actor.mustChange()) throw ApiError.forbidden();
        if(body.containsKey("age")) throw ApiError.bad("AGE_READ_ONLY","年龄由身份证号自动计算，不可修改");
        if(body.containsKey("idCardNumber")) throw ApiError.bad("ID_CARD_READ_ONLY","身份证号由管理员维护");
        Db.fields(body,"avatarAttachmentId","introduction","phone","email","gender","version");
        int expected=Db.version(body); var user=repository.user(actor,actor.id(),true);
        if(!"ACTIVE".equals(user.get("status"))||Boolean.TRUE.equals(user.get("must_change_password"))) throw ApiError.forbidden();
        if(((Number)user.get("version")).intValue()!=expected) throw ApiError.conflict();
        String phone=string(user.get("phone")),email=string(user.get("email")),gender=string(user.get("gender"));
        if(body.containsKey("phone")) {
            phone=nullableText(body,"phone",32);
            if(phone!=null&&!phone.matches("1[3-9][0-9]{9}")) throw ApiError.bad("INVALID_PHONE","手机号格式无效");
            repository.lockPhone(phone);
            if(phone!=null&&repository.phoneTaken(phone,actor.id())) throw new ApiError(409,"PHONE_CONFLICT","手机号已被使用");
        }
        if(body.containsKey("email")) {
            email=nullableText(body,"email",320);
            if(email!=null&&!Pattern.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$",email)) throw ApiError.bad("INVALID_EMAIL","邮箱格式无效");
        }
        if(body.containsKey("gender")) {
            gender=nullableText(body,"gender",32);
            if(!validGender(gender)) throw ApiError.bad("INVALID_GENDER","性别只能选择男或女");
        }
        var profile=repository.json(user.get("profile"));
        if(body.containsKey("introduction")) profile.put("introduction",nullableText(body,"introduction",20000));
        if(body.containsKey("avatarAttachmentId")) {
            String avatar=nullableText(body,"avatarAttachmentId",200);
            if(avatar!=null) repository.requireOwnAvatar(actor,avatar);
            profile.put("avatarAttachmentId",avatar);
        }
        // 只有本人明确改写该字段时才清除旧重复值；其他历史/非法数据由迁移保留。
        for(String field:List.of("phone","email","gender","age")) if(body.containsKey(field)) profile.remove(field);
        profile.remove("age");profile.remove("年龄");
        repository.update(actor,expected,phone,email,gender,null,profile); return get(actor,actor.id());
    }
    private static boolean validGender(String value) { return value==null||value.equals("男")||value.equals("女"); }
    private static String string(Object value) { return value==null?null:value.toString(); }
    private static String nullableText(Map<String,Object> body,String key,int max) {
        Object value=body.get(key); if(value==null) return null;
        if(!(value instanceof String text)) throw ApiError.bad("INVALID_FIELD",key+" 必须为文本或空值");
        String trimmed=text.trim(); if(trimmed.length()>max) throw ApiError.bad("INVALID_FIELD",key+" 长度超限"); return trimmed.isEmpty()?null:trimmed;
    }
}
