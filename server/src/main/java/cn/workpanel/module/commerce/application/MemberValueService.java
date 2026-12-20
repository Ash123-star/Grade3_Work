package cn.workpanel.module.commerce.application;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.api.MemberValueProjection;
import cn.workpanel.module.commerce.infrastructure.MemberValueRepository;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

/** 客户详情只读已确认的会员期，写入统一由会员原表确认处理。 */
@Service
public class MemberValueService implements MemberValueProjection {
    private final MemberValueRepository ledger;
    public MemberValueService(MemberValueRepository ledger){this.ledger=ledger;}

    @Override public Map<String,Object> visibleFields(Actor a,String customer,Set<String> grants){
        boolean founder="FOUNDER".equals(a.role());
        boolean fullHistory=founder||grants.contains("collection:memberHistory");
        OffsetDateTime cutoff=fullHistory?null:grants.stream().filter(k->k.startsWith("memberHistoryBefore:"))
            .map(k->OffsetDateTime.parse(k.substring(20))).max(Comparator.naturalOrder()).orElse(null);
        boolean history=fullHistory||cutoff!=null;
        boolean amounts=founder||grants.contains("collection:memberSummary");
        if(!history&&!amounts)return Map.of();
        var fields=new LinkedHashMap<String,Object>();
        if(history)fields.put("memberHistory",ledger.confirmedPeriods(a,customer,true,cutoff));
        if(amounts)ledger.confirmedPeriods(a,customer,false).stream().findFirst().ifPresent(p->fields.put("memberValue",p));
        return fields;
    }
}
