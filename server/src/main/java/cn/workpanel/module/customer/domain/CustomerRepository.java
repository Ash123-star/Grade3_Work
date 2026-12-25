package cn.workpanel.module.customer.domain;

import cn.workpanel.core.Actor;
import java.util.*;

/** All customer reads and writes are company-scoped; no cross-company lookup. */
public interface CustomerRepository {
    Actor current(Actor actor);
    Map<String,Object> list(Actor actor,String search,String kind,int cursor,int limit);
    Map<String,Object> directory(Actor actor,String search,String kind,Map<String,String> filters,int cursor,int limit);
    Map<String,Object> get(Actor actor,String id);
    Map<String,Object> lock(Actor actor,String id);
    Map<String,Object> byExternal(Actor actor,String externalId);
    void lockProfileWrites(Actor actor);
    boolean hasSimilarActiveProfile(Actor actor,CustomerDraft draft);
    Map<String,Object> create(Actor actor,CustomerDraft draft,List<CustomerDraft.Contact> contacts);
    Map<String,Object> update(Actor actor,String id,CustomerDraft draft,List<CustomerDraft.Contact> contacts);
    Map<String,Object> archive(Actor actor,String id,int version);
    default List<Map<String,Object>> progress(Actor actor,String customerId) {
        return progress(actor,customerId,ProgressFilter.ALL);
    }
    List<Map<String,Object>> progress(Actor actor,String customerId,ProgressFilter filter);
    Map<String,Object> progressEntry(Actor actor,String customerId,String progressId);
    List<Map<String,Object>> pendingProgress(Actor actor,String customerId);
    Map<String,Object> addProgress(Actor actor,String customerId,String stage,String note,String type,java.time.OffsetDateTime next,String review,String approver);
    void audit(Actor actor,String type,String id,Object before,Object after,String reason);
}
