package cn.workpanel.module.commerce;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.application.MemberOrderSheetService;
import cn.workpanel.module.commerce.domain.MemberOrderSheet;
import cn.workpanel.shared.application.SpreadsheetFiles;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MemberOrderSheetTest {
    final MemberOrderSheetService service=new MemberOrderSheetService((c,u)->true);
    final Actor actor=new Actor("a","c","ADMIN","","",false,false,false,"ACTIVE");
    final List<String> headers=new ArrayList<>(MemberOrderSheet.HEADERS.reversed());
    List<String> row(String id,String item,String paid,String used){
        var fields=Map.of("订单编号",id,"用户名称","同名用户","商品信息",item,"订单金额","10000.00","实付金额",paid,
            "会员权益已省金额",used,"订单状态","完成","支付状态","已支付","下单时间","2026-12-01 15:45:00");
        return headers.stream().map(h->fields.getOrDefault(h,"")).toList();
    }
    @Test void shuffledHeadersAndRepeatedItemsNeverSumOrderOrOpening(){
        String id="00000000000000000000123";
        var file=SpreadsheetFiles.write("sample","csv",headers,List.of(row(id,"会员","10000","2000"),row(id,"商品","10000.00","2000.00")));
        var preview=service.preview(actor,file.filename(),file.bytes());
        assertEquals(2,preview.sourceRows());assertEquals(1,preview.orders().size());
        var order=preview.orders().getFirst();
        assertEquals(id,order.orderId());assertEquals(List.of(2,3),order.rows());
        assertEquals("10000.00",order.paidAmount());assertEquals("2000.00",order.openingUsed());
        assertTrue(order.issues().contains("多商品订单须确认会员实付分摊"));
    }
    @Test void conflictingOrInvalidValuesAreNotSilentlyChosen(){
        var file=SpreadsheetFiles.write("sample","xlsx",headers,List.of(row("abc","会员","100","0"),row("abc","会员","90",""),
            row("","会员","-1","0"),row("","会员","0.001","0")));
        var preview=service.preview(actor,file.filename(),file.bytes());
        assertEquals(3,preview.orders().size());var order=preview.orders().getFirst();
        assertNull(order.paidAmount());assertNull(order.openingUsed());assertTrue(order.issues().contains("同单实付金额不一致"));
        for(var missing:preview.orders().subList(1,3)){assertNull(missing.paidAmount());assertTrue(missing.issues().contains("缺少订单编号"));}
        headers.set(0,headers.get(1));
        assertThrows(ApiError.class,()->MemberOrderSheet.rows(List.of(headers)));
    }
    @Test void nativeDatesAndRawDecimalsDoNotDependOnCellDisplay() throws Exception {
        try(var wb=new XSSFWorkbook()){
            var sheet=wb.createSheet();var head=sheet.createRow(0);var source=sheet.createRow(1);
            var values=row("00001","会员","10","0");
            for(int c=0;c<headers.size();c++){head.createCell(c).setCellValue(headers.get(c));source.createCell(c).setCellValue(values.get(c));}
            var date=source.getCell(headers.indexOf("会员到期日"));date.setCellValue(LocalDate.of(2020,1,1));
            var style=wb.createCellStyle();style.setDataFormat(wb.createDataFormat().getFormat("m/d/yy"));date.setCellStyle(style);
            var amount=source.getCell(headers.indexOf("实付金额"));amount.setCellValue(10.005);
            var display=wb.createCellStyle();display.setDataFormat(wb.createDataFormat().getFormat("0.00"));amount.setCellStyle(display);
            var bytes=new ByteArrayOutputStream();wb.write(bytes);
            var order=service.preview(actor,"a.xlsx",bytes.toByteArray()).orders().getFirst();
            assertNull(order.paidAmount());assertFalse(order.issues().contains("会员到期日无法识别"));
            source.getCell(headers.indexOf("订单编号")).setCellValue(1234567890123456d);
            bytes.reset();wb.write(bytes);
            assertEquals("IMPORT_IDENTIFIER",assertThrows(ApiError.class,()->service.preview(actor,"a.xlsx",bytes.toByteArray())).code);
        }
    }
}
