package cn.workpanel.module.customer;

import cn.workpanel.core.ApiError;
import cn.workpanel.module.customer.domain.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CustomerDraftTest {
    Map<String,Object> body() { return new HashMap<>(Map.of("kind","individual","name","  张三  ")); }
    @Test void normalizesCustomerAndRejectsUnknownFields() {
        var d=CustomerDraft.parse(body(),false);
        assertEquals("INDIVIDUAL",d.kind()); assertEquals("张三",d.name()); assertNull(d.externalId()); assertEquals("ACTIVE",d.status());
        for(String key:List.of("companyId","taskId","version")) {
            var b=body();b.put(key,"x");
            assertEquals("UNKNOWN_FIELD",assertThrows(ApiError.class,()->CustomerDraft.parse(b,false)).code);
        }
    }
    @Test void acceptsOwnerAndOnlyValidEnterpriseContacts() {
        var b=body();b.put("ownerId","owner");b.put("contacts",List.of(Map.of("name","联系人")));
        assertEquals("INVALID_CONTACTS",assertThrows(ApiError.class,()->CustomerDraft.parse(b,false)).code);
        b.put("kind","ENTERPRISE");
        assertEquals("owner",CustomerDraft.parse(b,false).ownerId());
        assertEquals("联系人",CustomerDraft.parse(b,false).contacts().getFirst().name());
        b.put("contacts",List.of(Map.of("id","other-contact","name","联系人")));
        assertEquals("INVALID_CONTACTS",assertThrows(ApiError.class,()->CustomerDraft.parse(b,false)).code);
    }
    @Test void rejectsInvalidKindEmailAndOversized() {
        var badKind=body();badKind.put("kind","TEAM");assertThrows(ApiError.class,()->CustomerDraft.parse(badKind,false));
        var badEmail=body();badEmail.put("email","bad");assertEquals("INVALID_EMAIL",assertThrows(ApiError.class,()->CustomerDraft.parse(badEmail,false)).code);
        var longName=body();longName.put("name","x".repeat(201));assertThrows(ApiError.class,()->CustomerDraft.parse(longName,false));
        var longNote=body();longNote.put("note","x".repeat(2001));assertThrows(ApiError.class,()->CustomerDraft.parse(longNote,false));
    }
    @Test void rejectsDigitsInNamesAndMalformedPhones() {
        var badName=body();badName.put("name","张三2");
        assertEquals("INVALID_CUSTOMER_NAME",assertThrows(ApiError.class,()->CustomerDraft.parse(badName,false)).code);
        var badPhone=body();badPhone.put("phone","13800138001aaa");
        assertEquals("INVALID_CUSTOMER_FIELD",assertThrows(ApiError.class,()->CustomerDraft.parse(badPhone,false)).code);
        var badContact=body();badContact.put("kind","ENTERPRISE");
        badContact.put("contacts",List.of(Map.of("name","联系人2")));
        assertEquals("INVALID_CONTACT_NAME",assertThrows(ApiError.class,()->CustomerDraft.parse(badContact,false)).code);
        var valid=body();valid.put("phone","021-60001006");
        assertEquals("021-60001006",CustomerDraft.parse(valid,false).phone());
    }
    @Test void updateRequiresPositiveVersionAndStatus() {
        var b=body();b.put("version",1);b.put("status","ARCHIVED");
        assertEquals(1,CustomerDraft.parse(b,true).version());
        for(Object version:List.of(0,-1,1.0,"1",true)) {
            b.put("version",version);
            assertEquals("INVALID_VERSION",assertThrows(ApiError.class,()->CustomerDraft.parse(b,true)).code);
        }
        b.put("version",1);b.put("status","DELETED");
        assertEquals("INVALID_STATUS",assertThrows(ApiError.class,()->CustomerDraft.parse(b,true)).code);
    }
}
