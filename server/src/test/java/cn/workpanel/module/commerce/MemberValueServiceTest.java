package cn.workpanel.module.commerce;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.MemberValueService;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemberValueServiceTest {
    private static final Actor EMPLOYEE = new Actor("user","company","EMPLOYEE","","",true,true,false,"ACTIVE");

    @Test void fullMemberHistoryGrantWinsOverSnapshotCutoff() {
        var ledger = mock(MemberValueRepository.class);
        var full = List.<Map<String,Object>>of(Map.of("id","new-period"));
        when(ledger.confirmedPeriods(EMPLOYEE,"customer",true,(OffsetDateTime)null)).thenReturn(full);
        when(ledger.confirmedPeriods(EMPLOYEE,"customer",false)).thenReturn(List.of());
        var fields = new MemberValueService(ledger).visibleFields(EMPLOYEE,"customer",
            Set.of("collection:memberHistory","memberHistoryBefore:2026-01-01T00:00:00.000Z"));
        assertEquals(full,fields.get("memberHistory"));
        verify(ledger).confirmedPeriods(EMPLOYEE,"customer",true,(OffsetDateTime)null);
        verify(ledger,never()).confirmedPeriods(EMPLOYEE,"customer",true,OffsetDateTime.parse("2026-01-01T00:00:00.000Z"));
    }

    @Test void multipleSnapshotsUseLatestShareTimeCutoff() {
        var ledger = mock(MemberValueRepository.class);
        var latest = OffsetDateTime.parse("2026-02-01T00:00:00.000Z");
        when(ledger.confirmedPeriods(EMPLOYEE,"customer",true,latest)).thenReturn(List.of(Map.of("id","before-latest")));
        var fields = new MemberValueService(ledger).visibleFields(EMPLOYEE,"customer",Set.of(
            "memberHistoryBefore:2026-01-01T00:00:00.000Z",
            "memberHistoryBefore:2026-02-01T00:00:00.000Z"));
        assertEquals(List.of(Map.of("id","before-latest")),fields.get("memberHistory"));
        verify(ledger).confirmedPeriods(EMPLOYEE,"customer",true,latest);
    }
}
