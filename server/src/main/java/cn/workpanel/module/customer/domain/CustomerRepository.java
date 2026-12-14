package cn.workpanel.module.customer.domain;

import cn.workpanel.core.Actor;
import java.util.*;

/** All customer reads and writes are company-scoped; no cross-company lookup. */
public interface CustomerRepository {
    record RedemptionReceipt(Map<String,Object> redemption,long used,Long remaining) {}

    Actor current(Actor actor);
    Map<String,Object> list(Actor actor,String search,String kind,int cursor,int limit);
    Map<String,Object> directory(Actor actor,String search,String kind,Map<String,String> filters,int cursor,int limit);
    Map<String,Object> get(Actor actor,String id);
    Map<String,Object> lock(Actor actor,String id);
    Map<String,Object> byExternal(Actor actor,String externalId);
    void lockProfileWrites(Actor actor);
    boolean hasSimilarActiveProfile(Actor actor,CustomerDraft draft);
    void requireActiveOwners(Actor actor,List<String> ownerIds);
    Map<String,Object> create(Actor actor,CustomerDraft draft,List<CustomerDraft.Contact> contacts);
    Map<String,Object> update(Actor actor,String id,CustomerDraft draft,List<CustomerDraft.Contact> contacts);
    Map<String,Object> membership(Actor actor,String customerId);
    Map<String,Object> upsertMembership(Actor actor,String customerId,MembershipDraft draft);
    List<Map<String,Object>> benefits(Actor actor,String customerId);
    Map<String,Object> createBenefit(Actor actor,String customerId,BenefitDraft draft);
    Map<String,Object> benefit(Actor actor,String customerId,String benefitId,boolean lock);
    RedemptionReceipt redemptionByKey(Actor actor,String benefitId,String eventKey);
    List<Map<String,Object>> redemptions(Actor actor,String benefitId);
    RedemptionReceipt insertRedemption(Actor actor,String customerId,String benefitId,String eventKey,String note,long used,Long remaining);
    long redemptionCount(Actor actor,String benefitId);
    List<Map<String,Object>> progress(Actor actor,String customerId);
    Map<String,Object> progressEntry(Actor actor,String customerId,String progressId);
    List<Map<String,Object>> pendingProgress(Actor actor,String customerId);
    Map<String,Object> addProgress(Actor actor,String customerId,String stage,String note,String type,java.time.OffsetDateTime next,String review,String approver);
    void audit(Actor actor,String type,String id,Object before,Object after,String reason);
}
