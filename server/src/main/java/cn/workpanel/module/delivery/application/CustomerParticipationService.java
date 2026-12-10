package cn.workpanel.module.delivery.application;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.application.MemberValueService;
import cn.workpanel.module.customer.domain.CustomerSharing;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.module.delivery.domain.DeliveryPolicy;
import cn.workpanel.module.delivery.infrastructure.DeliveryRepository;
import cn.workpanel.shared.application.CommandKeys;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerParticipationService {
    public record Registration(Map<String,Object> participation, MemberValueService.Debit debit){}
    private final DeliveryRepository deliveries;
    private final CustomerSharingRepository sharing;
    private final MemberValueService value;
    private final CommandKeys keys;
    private final cn.workpanel.module.customer.infrastructure.CustomerProgressAttachmentRepository files;

    public CustomerParticipationService(DeliveryRepository deliveries,CustomerSharingRepository sharing,
            MemberValueService value,CommandKeys keys,cn.workpanel.module.customer.infrastructure.CustomerProgressAttachmentRepository files){
        this.deliveries=deliveries;this.sharing=sharing;this.value=value;this.keys=keys;
        this.files=files;
    }
    private void requireScope(Actor a,String customer,boolean charge){
        DeliveryPolicy.requireActiveReader(a);
        var editable=sharing.editable(a,customer);
        if(!CustomerSharing.founder(a)&&editable.stream().noneMatch(CustomerSharing::allowsFollowup))
            throw ApiError.forbidden();
        if(charge&&!editable.contains("collection:memberDebit"))throw ApiError.forbidden();
    }
    @Transactional
    public Map<String,Object> register(Actor request,String customer,Registration registration,String key){
        if(registration==null||registration.participation()==null)
            throw ApiError.bad("INVALID_PARTICIPATION","缺少参与记录");
        boolean charge=registration.debit()!=null;
        requireScope(deliveries.actor(request,false),customer,charge);
        if(!"ACTIVE".equals(sharing.lock(request,customer).get("status")))
            throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
        Actor a=deliveries.actor(request,true);
        requireScope(a,customer,charge);
        var input=registration.participation();
        Db.fields(input,"activityId","kind","title","businessDate","ownerId","participants","location","outcome","attachmentIds");
        var attachments=CustomerSharing.attachments(input.get("attachmentIds"));
        String activity=input.get("activityId")==null?null:DeliveryPolicy.text(input,"activityId",128);
        var payload=new TreeMap<String,Object>();
        payload.put("customer",customer);payload.put("participation",input);payload.put("debit",registration.debit());
        return keys.execute(a,"CUSTOMER_PARTICIPATION",key,payload,()->{
            var fields=new HashMap<>(input);
            if(activity!=null)fields.putAll(deliveries.activeActivity(a,activity));
            var draft=DeliveryPolicy.draft(fields);
            if(!DeliveryPolicy.isCompanyReader(a)&&!draft.employees().contains(a.id()))throw ApiError.forbidden();
            deliveries.validateEmployees(a,draft);
            String id=Db.id();
            deliveries.insert(a,id,customer,draft,activity);
            deliveries.markCustomerScoped(a,id);
            files.bindParticipation(a,customer,id,attachments);
            deliveries.auditCreate(a,id,draft.snapshot());
            var receipt=new LinkedHashMap<String,Object>();
            receipt.put("id",id);receipt.put("version",1);
            if(charge){
                var transaction=value.debit(a,customer,id,registration.debit(),"participation:"+id);
                receipt.put("transactionId",transaction.get("id"));
                receipt.put("balance",transaction.get("balance"));
            }
            return receipt;
        });
    }
}
