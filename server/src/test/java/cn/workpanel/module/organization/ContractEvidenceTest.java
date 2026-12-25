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
    @Test void suggestsExplicitSigningDateAndMonthlyPay(){
        assertEquals(Map.of("signedOn","2026-01-03","monthlySalary","12800.50"),
            ContractEvidence.signingFields("""
                签订日期：二〇二六年一月三日
                合同期限自2026年1月6日至2027年1月5日。
                乙方月工资为人民币 12,800.50 元，试用期月工资 9800.00 元。
                """));
        assertTrue(ContractEvidence.signingFields("合同期限自2026年1月6日起。试用期月工资 9800.00 元。").isEmpty());
        assertTrue(ContractEvidence.signingFields("""
            签署日期：2026-01-03，签署日期：2026-01-04。月薪 12000 元，月工资 14000 元。
            """).isEmpty());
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
