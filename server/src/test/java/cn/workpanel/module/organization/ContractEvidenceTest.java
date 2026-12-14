package cn.workpanel.module.organization;

import cn.workpanel.module.organization.domain.ContractEvidence;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContractEvidenceTest {
    private static Map<String,Object> response(Map<String,Object> fields){
        return Map.of("isValidEmploymentContract",true,"documentCategory","EMPLOYMENT_CONTRACT","fields",fields);
    }
    private static Map<String,Object> field(String value,String evidence){
        return Map.of("value",value,"evidence",evidence,"confidence",0.98);
    }
    @Test void rejectsNoiseMissingIdentityAndFabricatedValues(){
        assertNotNull(ContractEvidence.reject("劳动合同"));
        assertNotNull(ContractEvidence.reject("运单号 甲方"+"12345678".repeat(5)));
        String source="劳动合同 乙方：张三  手机号：13100000000 身份证号：110105194912310021 合同期限三年 自二〇二六年十二月十五日起";
        assertNull(ContractEvidence.reject(source));
        assertTrue(ContractEvidence.verify(source,response(Map.of("phone",field("13100000000","13100000000")))).isEmpty());
        var result=ContractEvidence.verify(source,response(Map.of(
            "name",field("张三","乙方:张三"),"phone",field("13100000001","手机号：13100000000"),
            "idCardNumber",field("110105194912310021","身份证号：110105194912310021"),
            "startsOn",field("2026-12-15","自二〇二六年十二月十五日起"),"duties",field("管理","工作内容：管理")))).orElseThrow();
        assertFalse(result.fields().containsKey("phone"));
        assertFalse(result.fields().containsKey("duties"));
        assertFalse(result.fields().containsKey("age"));
        assertTrue(result.warnings().toString().contains("校验位"));
        assertEquals("2029-12-14",result.fields().get("endsOn"));
    }
}
