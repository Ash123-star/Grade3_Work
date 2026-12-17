package cn.workpanel.module.organization;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.*;import cn.workpanel.module.organization.domain.ContractDates;import org.junit.jupiter.api.Test;import java.time.*;import java.util.*;import static org.junit.jupiter.api.Assertions.*;
class ContractDatesTest {
 @Test void signedDateRequiresExplicitConfirmationAndRealisticDates(){
  var today=ContractDates.today();
  assertEquals(today,ContractDates.signed(Map.of("signedOn",today.toString(),"signedConfirmed",true),today));
  for(Object invalid:List.of(false,"true",1))
   assertThrows(ApiError.class,()->ContractDates.signed(Map.of("signedOn",today.toString(),"signedConfirmed",invalid),today));
  assertThrows(ApiError.class,()->ContractDates.signed(Map.of("signedOn",today.plusDays(1).toString(),"signedConfirmed",true),today.plusDays(2)));
  assertThrows(ApiError.class,()->ContractDates.signed(Map.of("signedOn",today.toString(),"signedConfirmed",true),today.minusDays(1)));
 }
 @Test void exactReminderDates(){LocalDate end=LocalDate.of(2028,3,1);assertTrue(ContractDates.due(end,end.minusDays(30),30));assertTrue(ContractDates.due(end,end.minusDays(7),7));assertTrue(ContractDates.due(end,end,0));assertFalse(ContractDates.due(end,end.minusDays(1),0));}
 @Test void rejectsInvalidDate(){assertThrows(ApiError.class,()->ContractDates.date(Map.of("date","2026-02-30"),"date"));assertEquals(LocalDate.of(2028,2,29),ContractDates.date(Map.of("date","2028-02-29"),"date"));}
}
