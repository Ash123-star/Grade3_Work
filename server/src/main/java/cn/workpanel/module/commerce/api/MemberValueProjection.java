package cn.workpanel.module.commerce.api;

import cn.workpanel.core.Actor;
import java.util.*;

/** CRM has already loaded the effective grants for this customer in its detail transaction. */
public interface MemberValueProjection {
    Map<String,Object> visibleFields(Actor actor,String customer,Set<String> grants);
}
