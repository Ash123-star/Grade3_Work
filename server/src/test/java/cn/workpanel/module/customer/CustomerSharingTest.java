package cn.workpanel.module.customer;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.CustomerSharing;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CustomerSharingTest {
    @Test void projectsOnlyExplicitFieldsAndKeepsNewFieldsPrivate() {
        var profile=Map.<String,Object>of("id","cus_1","name","张三","phone","secret","newField","secret");
        assertEquals(Map.of("id","cus_1","name","张三"),CustomerSharing.project(profile,Set.of("field:name","field:newField")));
        assertEquals(Map.of("id","cus_1"),CustomerSharing.project(profile,Set.of()));
    }
    @Test void validatesResourcesWithoutAcceptingUnknownShapesOrDuplicates() {
        assertEquals(Set.of(),CustomerSharing.resources(List.of()));
        assertThrows(ApiError.class,()->CustomerSharing.resources(List.of("field:name","field:name")));
        assertThrows(ApiError.class,()->CustomerSharing.resources(List.of("all")));
        assertThrows(ApiError.class,()->CustomerSharing.resources("field:name"));
    }
    @Test void adminDoesNotInheritFounderProfileAuthority() {
        var admin=new Actor("u","c","ADMIN","","",true,true,false,"ACTIVE");
        assertThrows(ApiError.class,()->CustomerSharing.requireFounder(admin));
        CustomerSharing.requireFounder(new Actor("f","c","FOUNDER","","",true,true,false,"ACTIVE"));
    }
    @Test void attachmentReferencesHaveBoundedUniqueIdentifiers() {
        assertEquals(List.of(),CustomerSharing.attachments(null));
        assertEquals(List.of("a","b"),CustomerSharing.attachments(List.of("b","a")));
        assertThrows(ApiError.class,()->CustomerSharing.attachments(List.of("a","a")));
        assertThrows(ApiError.class,()->CustomerSharing.attachments(List.of("a","b","c","d","e","f")));
        assertThrows(ApiError.class,()->CustomerSharing.attachments(List.of(" ")));
        assertThrows(ApiError.class,()->CustomerSharing.attachments("a"));
    }
}
