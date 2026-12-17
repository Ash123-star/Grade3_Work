package cn.workpanel.module.organization.domain;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.auth.domain.AuthPolicy;
import java.util.Map;

/** 管理员录入字段白名单；角色和公司只取服务端身份。 */
public record EmployeeProvisioning(String account, String password, String phone, String name, String department, String team, String manager, String gender, String idCardNumber, String businessPosition,String jobTitle) {
    public static EmployeeProvisioning parse(Map<String,Object> body) { return parse(body,false); }
    public static EmployeeProvisioning parse(Map<String,Object> body,boolean founder) {
        if(founder && !Db.str(body,"managerId").isBlank())throw ApiError.bad("INVALID_MANAGER","创始人不设直属上级");
        Db.fields(body,"account","password","phone","name","departmentId","teamId","managerId","gender","idCardNumber","businessPosition","jobTitle");
        String account=Db.required(body,"account"),phone=Db.required(body,"phone"),name=Db.required(body,"name");
        EmployeeInput.account(account);EmployeeInput.phone(phone);name=EmployeeInput.name(body.get("name"));
        String gender=EmployeeIdentity.gender(body.get("gender")),card=EmployeeIdentity.idCard(body.get("idCardNumber"));
        EmployeeInput.genderMatches(gender,card);
        return new EmployeeProvisioning(account,AuthPolicy.password(body,"password"),phone,name,Db.required(body,"departmentId"),founder?Db.str(body,"teamId"):Db.required(body,"teamId"),founder?"":Db.required(body,"managerId"),gender,card,EmployeeInput.position(body.get("businessPosition")),EmployeePosition.parse(body.get("jobTitle")));
    }
}
