package cn.workpanel.module.commerce.application;
import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.module.commerce.domain.CommerceImport.OrderStatus;
import cn.workpanel.shared.application.SpreadsheetFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Service
public class CommerceExportService {
    private static final DateTimeFormatter LOCAL_TIME=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));
    private static String label(OrderStatus status){
        return switch(status){
            case PENDING_PAYMENT -> "待支付"; case PAID -> "已支付"; case COMPLETED -> "已完成";
            case CANCELLED -> "已取消"; case REFUNDED -> "已退款"; case PARTIALLY_REFUNDED -> "部分退款";
        };
    }
    private final CommerceService commerce;
    public CommerceExportService(CommerceService commerce){this.commerce=commerce;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public SpreadsheetFiles.File export(Actor actor,CommerceService.OrderFilter filter,String format){
        actor.requireAdmin();
        var rows=new ArrayList<List<String>>();
        for(int offset=0;;offset+=100){
            var page=commerce.orders(actor,filter,offset,100);
            if(page.total()>2000)throw ApiError.bad("EXPORT_TOO_LARGE","超过2000条，请缩小筛选范围");
            for(var order:page.items())rows.add(List.of(order.externalOrderId(),Objects.toString(order.externalMemberId(),""),label(order.status()),order.currency(),order.amount(),LOCAL_TIME.format(order.orderedAt()),LOCAL_TIME.format(order.sourceUpdatedAt()),order.importId(),String.valueOf(order.sourceRow())));
            if(page.nextCursor()==null)break;
        }
        return SpreadsheetFiles.write("商城订单",format,List.of("外部订单号","外部会员号","订单状态","币种","原始订单金额（非财务实收）","下单时间（上海）","源更新时间（上海）","导入批次","源文件行"),rows);
    }
}
