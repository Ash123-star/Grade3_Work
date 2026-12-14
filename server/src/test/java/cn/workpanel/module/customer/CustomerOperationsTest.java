package cn.workpanel.module.customer;

import cn.workpanel.core.ApiError;
import cn.workpanel.module.customer.domain.CustomerOperations.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CustomerOperationsTest {
    @Test void validatesWholeBatchBeforeLocking() {
        List<Selection> max=IntStream.range(0,500).mapToObj(i->new Selection("customer-"+i,1)).toList();
        assertDoesNotThrow(()->new Handoff("x","y","a".repeat(200),max).validate());
        var overflow=new ArrayList<>(max);
        overflow.add(new Selection("extra",2));
        for(var bad:List.of(overflow,List.of(max.getFirst(),max.getFirst()),List.of(new Selection("c",0))))
            assertThrows(ApiError.class,()->new Handoff("x","y","a",bad).validate());
        assertThrows(ApiError.class,()->new Handoff("x","x","a",max).validate());
        assertThrows(ApiError.class,()->new Handoff("x","y"," ",max).validate());
        assertThrows(ApiError.class,()->new Handoff("x","y","a".repeat(201),max).validate());
    }
    @Test void distinguishesReminderEventsFromStatisticalFilters() {
        for(var f:Filter.values()){
            var command=new Reminder("c",f,"event",0,true);
            if(Set.of(Filter.BIRTHDAY,Filter.FOLLOW,Filter.QUIET).contains(f))assertDoesNotThrow(command::validate);
            else assertThrows(ApiError.class,command::validate);
        }
        assertThrows(ApiError.class,()->new Reminder("c",Filter.FOLLOW,"",-1,null).validate());
    }
}
