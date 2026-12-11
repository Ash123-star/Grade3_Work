package cn.workpanel.module.organization;
import cn.workpanel.module.organization.domain.ContractLifecycle;
import cn.workpanel.core.ApiError;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ContractLifecycleTest {
    @Test void signedCannotBeOverwrittenAndIncompleteTermsCannotBecomeReady(){
        assertThrows(ApiError.class,()->ContractLifecycle.transition("SIGNED","DRAFT",false));
        assertDoesNotThrow(()->ContractLifecycle.transition("SIGNED","DRAFT",true));
        assertThrows(ApiError.class,()->ContractLifecycle.transition("DRAFT","SIGNED",false));
        assertThrows(ApiError.class,()->ContractLifecycle.ready(Map.of(),"FIXED",LocalDate.now(),LocalDate.now()));
        assertThrows(ApiError.class,()->ContractLifecycle.date("2026-02-30","日期",true));
        assertNull(ContractLifecycle.date(null,"日期",false));
    }
}
