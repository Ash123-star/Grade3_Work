package cn.workpanel.module.commerce.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.domain.MemberOrderSheet;
import cn.workpanel.shared.application.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static cn.workpanel.shared.application.SpreadsheetFiles.NumericColumn.*;

@Service
public class MemberOrderSheetService {
    private static final Map<String,SpreadsheetFiles.NumericColumn> TYPES=Map.of(
        "手机号",IDENTIFIER,"订单编号",IDENTIFIER,"交易单号",IDENTIFIER,"快递单号",IDENTIFIER,
        "订单金额",DECIMAL,"实付金额",DECIMAL,"会员权益已省金额",DECIMAL,"下单时间",DATE,"会员到期日",DATE);
    private final DesignatedAdministrator administrator;
    public MemberOrderSheetService(DesignatedAdministrator administrator){this.administrator=administrator;}
    private void require(Actor actor){
        if(!administrator.allows(actor.company(),actor.id()))throw ApiError.forbidden();
    }
    public SpreadsheetFiles.File template(Actor actor,String format){
        require(actor);
        return SpreadsheetFiles.write("会员订单原表",format,MemberOrderSheet.HEADERS,List.of());
    }
    public MemberOrderSheet.Preview preview(Actor actor,String name,byte[] bytes){
        return MemberOrderSheet.preview(source(actor,name,bytes));
    }
    public List<MemberOrderSheet.Source> source(Actor actor,String name,byte[] bytes){
        require(actor);
        if(name==null||name.isBlank()||name.length()>255)throw ApiError.bad("INVALID_IMPORT_FILE","文件名无效");
        if(bytes.length>1024*1024)throw new ApiError(413,"COMMERCE_FILE_TOO_LARGE","文件上限为1 MiB");
        return MemberOrderSheet.rows(SpreadsheetFiles.read(name,bytes,TYPES));
    }
}
