package cn.workpanel.module.commerce.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.shared.application.SpreadsheetFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
public class CommerceExportService {
    private final CommerceService commerce;
    public CommerceExportService(CommerceService commerce){this.commerce=commerce;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public SpreadsheetFiles.File export(Actor actor,CommerceService.OrderFilter filter,String format){
        actor.requireAdmin();
        var rows=new ArrayList<List<String>>();
        for(int offset=0;;offset+=100){
            var page=commerce.orders(actor,filter,offset,100);
            if(page.total()>2000)throw ApiError.bad("EXPORT_TOO_LARGE","超过2000条，请缩小筛选范围");
            for(var order:page.items())rows.add(List.of(order.externalOrderId(),Objects.toString(order.externalMemberId(),""),order.status().name(),order.currency(),order.amount(),String.valueOf(order.orderedAt()),String.valueOf(order.sourceUpdatedAt()),order.importId(),String.valueOf(order.sourceRow())));
            if(page.nextCursor()==null)break;
        }
        return SpreadsheetFiles.write("商城订单",format,List.of("外部订单号","外部会员号","订单状态","币种","原始订单金额","下单时间","源更新时间","导入批次","源文件行"),rows);
    }
}
